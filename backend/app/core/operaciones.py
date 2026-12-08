"""Contexto de petición, autoridad exclusiva, idempotencia, auditoría y cursor."""

from __future__ import annotations

import hashlib
import json
import uuid
from collections.abc import Iterator
from dataclasses import dataclass
from datetime import UTC, datetime
from typing import Annotated, Any

from fastapi import Depends, Header
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.db import get_db
from app.core.errors import ErrorMotoStock
from app.core.security import decodificar_access_token
from app.models.audit import Auditoria
from app.models.auth import Dispositivo, Sesion, Usuario
from app.models.control import ControlOperativo
from app.models.sync import CambioSincronizacion, OperacionSincronizacion

_bearer = HTTPBearer(auto_error=False)


class ErrorAutoridad(ErrorMotoStock):
    """Rechazo de fencing: autoridad, época o etapa no válidas.

    No es un conflicto comercial: en push no consume secuencia ni guarda recibo, y la
    operación sigue en la cola del cliente para conciliación (ADR-0003).
    """

    def __init__(self, codigo: str, mensaje: str, *, detalles: dict[str, Any] | None = None):
        super().__init__(codigo, mensaje, status_code=409, detalles=detalles)


@dataclass(frozen=True)
class Contexto:
    sesion: Session
    usuario: Usuario
    dispositivo: Dispositivo
    sesion_actual: Sesion


def _ahora() -> datetime:
    return datetime.now(UTC)


def obtener_contexto(
    credenciales: Annotated[HTTPAuthorizationCredentials | None, Depends(_bearer)],
    sesion: Annotated[Session, Depends(get_db)],
) -> Contexto:
    if credenciales is None:
        raise ErrorMotoStock("NO_AUTENTICADO", "Falta el token de acceso.", status_code=401)
    payload = decodificar_access_token(credenciales.credentials)
    sesion_actual = sesion.get(Sesion, uuid.UUID(payload["sid"]))
    if sesion_actual is None or sesion_actual.revocado_en is not None:
        raise ErrorMotoStock("SESION_REVOCADA", "La sesión no está vigente.", status_code=401)
    if sesion_actual.expiracion <= _ahora():
        raise ErrorMotoStock("SESION_EXPIRADA", "La sesión expiró.", status_code=401)
    usuario = sesion.get(Usuario, sesion_actual.usuario_id)
    dispositivo = sesion.get(Dispositivo, sesion_actual.dispositivo_id)
    if usuario is None or not usuario.activo:
        raise ErrorMotoStock("USUARIO_INACTIVO", "Usuario no disponible.", status_code=401)
    if dispositivo is None or not dispositivo.activo or dispositivo.revocado_en is not None:
        raise ErrorMotoStock("DISPOSITIVO_REVOCADO", "Dispositivo no disponible.", status_code=401)
    if str(dispositivo.id) != payload["did"]:
        raise ErrorMotoStock("TOKEN_INVALIDO", "Token inválido.", status_code=401)
    sesion_actual.ultimo_uso = _ahora()
    dispositivo.ultima_conexion = _ahora()
    return Contexto(
        sesion=sesion,
        usuario=usuario,
        dispositivo=dispositivo,
        sesion_actual=sesion_actual,
    )


def exigir_headers_comerciales(
    idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
    control_version: str | None = Header(default=None, alias="X-Control-Version"),
) -> tuple[uuid.UUID, int]:
    if not idempotency_key:
        raise ErrorMotoStock(
            "FALTA_IDEMPOTENCY_KEY", "Falta la cabecera Idempotency-Key.", status_code=422
        )
    try:
        clave = uuid.UUID(idempotency_key)
    except ValueError as exc:
        raise ErrorMotoStock(
            "IDEMPOTENCY_KEY_INVALIDA", "La clave no es un UUID.", status_code=422
        ) from exc
    if control_version is None:
        raise ErrorMotoStock(
            "FALTA_CONTROL_VERSION", "Falta la cabecera X-Control-Version.", status_code=422
        )
    try:
        version = int(control_version)
    except ValueError as exc:
        raise ErrorMotoStock(
            "CONTROL_VERSION_INVALIDA", "X-Control-Version debe ser entero.", status_code=422
        ) from exc
    if version < 0:
        raise ErrorMotoStock(
            "CONTROL_VERSION_INVALIDA", "Versión de control negativa.", status_code=422
        )
    return clave, version


def hash_operacion(tipo: str, contenido: dict[str, Any], version_control: int) -> str:
    canonico = json.dumps(
        {"tipo": tipo, "version_control": version_control, "contenido": contenido},
        sort_keys=True,
        separators=(",", ":"),
        ensure_ascii=False,
    )
    return hashlib.sha256(canonico.encode("utf-8")).hexdigest()


def bloquear_control(sesion: Session) -> ControlOperativo:
    control = sesion.execute(
        select(ControlOperativo)
        .where(ControlOperativo.id == 1)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).scalar_one_or_none()
    if control is None:
        raise ErrorMotoStock("CONTROL_NO_INICIALIZADO", "Falta control operativo.", status_code=503)
    return control


def epoca_origen_drenaje(control: ControlOperativo) -> int:
    """Época del móvil origen durante DRENANDO_MOVIL.

    `solicitar_transferencia` incrementa `version_control` exactamente en 1 al pasar a
    TRANSFERRING; las operaciones que el móvil registró offline antes de congelarse
    llevan la época anterior y son las únicas que se drenan.
    """
    return control.version_control - 1


def validar_autoridad(
    control: ControlOperativo, contexto: Contexto, version: int, *, es_push: bool = False
) -> None:
    dispositivo = contexto.dispositivo
    if control.estado == "UNASSIGNED":
        control.dispositivo_autorizado_id = dispositivo.id
        control.estado = "MOBILE_ACTIVE" if dispositivo.tipo == "MOBILE" else "DESKTOP_ACTIVE"
        control.version_control += 1
        return
    if control.estado == "TRANSFERRING":
        # Durante el drenaje solo se acepta el replay ordenado (push) del móvil origen
        # con la época en que registró sus operaciones; nunca escrituras REST nuevas.
        drenando = (
            es_push
            and control.origen_id == dispositivo.id
            and control.etapa == "DRENANDO_MOVIL"
            and version == epoca_origen_drenaje(control)
        )
        if drenando:
            return
        raise ErrorAutoridad(
            "TRANSFERENCIA_EN_CURSO",
            "Hay una transferencia de control en curso.",
            detalles={"transferencia_id": str(control.transferencia_id)},
        )
    if control.version_control != version:
        raise ErrorAutoridad(
            "CONTROL_VERSION_OBSOLETA",
            "La versión de control no es la vigente.",
            detalles={"version_control": control.version_control},
        )
    if control.dispositivo_autorizado_id != dispositivo.id:
        raise ErrorAutoridad(
            "SIN_AUTORIDAD",
            "Este dispositivo no tiene autoridad comercial.",
            detalles={"version_control": control.version_control},
        )
    esperado = "MOBILE_ACTIVE" if dispositivo.tipo == "MOBILE" else "DESKTOP_ACTIVE"
    if control.estado != esperado:
        raise ErrorAutoridad(
            "SIN_AUTORIDAD",
            "El estado de control no corresponde al dispositivo.",
        )


def registrar_auditoria(
    sesion: Session,
    contexto: Contexto,
    *,
    accion: str,
    entidad: str,
    entidad_id: str | None,
    valor_anterior: dict[str, Any] | None = None,
    valor_nuevo: dict[str, Any] | None = None,
    motivo: str | None = None,
    operacion_id: uuid.UUID | None = None,
) -> None:
    sesion.add(
        Auditoria(
            usuario_id=contexto.usuario.id,
            dispositivo_id=contexto.dispositivo.id,
            actor_tipo="OWNER",
            accion=accion,
            entidad=entidad,
            entidad_id=entidad_id,
            valor_anterior=valor_anterior,
            valor_nuevo=valor_nuevo,
            motivo=motivo,
            fecha_operacion=_ahora(),
            operacion_id=operacion_id,
        )
    )


def registrar_cambio(
    sesion: Session,
    control: ControlOperativo,
    *,
    operacion_id: uuid.UUID,
    grupo_id: uuid.UUID,
    entidad: str,
    entidad_id: str,
    tipo_cambio: str,
    version: int,
    contenido: dict[str, Any],
) -> None:
    control.ultimo_cursor += 1
    sesion.add(
        CambioSincronizacion(
            id=control.ultimo_cursor,
            operacion_id=operacion_id,
            grupo_id=grupo_id,
            entidad=entidad,
            entidad_id=entidad_id,
            tipo_cambio=tipo_cambio,
            version=version,
            contenido=contenido,
        )
    )


class OperacionComercial:
    """Bloquea control, valida autoridad y garantiza recibo idempotente."""

    def __init__(
        self,
        contexto: Contexto,
        clave: uuid.UUID,
        version_control: int,
        tipo: str,
        contenido: dict[str, Any],
        *,
        secuencia_local: int | None = None,
    ) -> None:
        self.contexto = contexto
        self.sesion = contexto.sesion
        self.clave = clave
        self.version_control = version_control
        self.tipo = tipo
        self.contenido = contenido
        self.secuencia_local = secuencia_local
        self.hash = hash_operacion(tipo, contenido, version_control)
        self.control: ControlOperativo | None = None
        self.repetida: dict[str, Any] | None = None
        self.grupo_id = uuid.uuid4()
        self._exito = False

    def __enter__(self) -> OperacionComercial:
        self.control = bloquear_control(self.sesion)
        recibo = self.sesion.get(OperacionSincronizacion, self.clave)
        if recibo is not None:
            if (
                recibo.dispositivo_id != self.contexto.dispositivo.id
                or recibo.tipo_operacion != self.tipo
                or recibo.hash_contenido != self.hash
            ):
                raise ErrorMotoStock(
                    "IDEMPOTENCIA_CONFLICTO",
                    "La clave ya se usó con otro contenido.",
                    status_code=409,
                )
            self.repetida = recibo.resultado
            return self
        validar_autoridad(
            self.control,
            self.contexto,
            self.version_control,
            es_push=self.secuencia_local is not None,
        )
        return self

    def registrar_exito(self, resultado: dict[str, Any]) -> None:
        assert self.control is not None
        self.sesion.add(
            OperacionSincronizacion(
                id=self.clave,
                dispositivo_id=self.contexto.dispositivo.id,
                tipo_operacion=self.tipo,
                secuencia_local=self.secuencia_local,
                # En push, la época de la operación (puede ser la del móvil que drena);
                # las secuencias se cuentan por (dispositivo, época).
                version_control=(
                    self.version_control
                    if self.secuencia_local is not None
                    else self.control.version_control
                ),
                contenido=self.contenido,
                hash_contenido=self.hash,
                estado="PROCESADA",
                resultado=resultado,
                creado_en_dispositivo=_ahora(),
                procesado_en=_ahora(),
            )
        )
        self._exito = True

    def __exit__(
        self, tipo_exc: type[BaseException] | None, exc: BaseException | None, tb: object
    ) -> None:
        if tipo_exc is not None:
            self.sesion.rollback()
            return
        if self.repetida is not None:
            self.sesion.rollback()
            return
        self.sesion.commit()

    @property
    def resultado_repetido(self) -> dict[str, Any] | None:
        return self.repetida

    @property
    def control_actual(self) -> ControlOperativo:
        assert self.control is not None
        return self.control


def iterar_contexto(contexto: Contexto) -> Iterator[Contexto]:
    yield contexto
