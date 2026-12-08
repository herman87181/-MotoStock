"""Contexto de petición, autoridad exclusiva, idempotencia, auditoría y cursor."""

from __future__ import annotations

import hashlib
import json
import uuid
from collections.abc import Iterator
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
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
from app.realtime.notificaciones import encolar_cambio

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


def validar_token(sesion: Session, token: str) -> Contexto:
    """Valida un access token contra la sesión persistida (revocación incluida).

    La usan la dependencia REST y el handshake/revalidación del WebSocket.
    """
    payload = decodificar_access_token(token)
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


def obtener_contexto_password_temporal(
    credenciales: Annotated[HTTPAuthorizationCredentials | None, Depends(_bearer)],
    sesion: Annotated[Session, Depends(get_db)],
) -> Contexto:
    if credenciales is None:
        raise ErrorMotoStock("NO_AUTENTICADO", "Falta el token de acceso.", status_code=401)
    return validar_token(sesion, credenciales.credentials)


def obtener_contexto(
    contexto: Annotated[Contexto, Depends(obtener_contexto_password_temporal)],
) -> Contexto:
    """Contexto normal: con contraseña temporal (reset administrativo) solo se
    permite consultar la sesión, cerrarla o cambiar la contraseña (docs/08, H-23)."""
    if contexto.usuario.debe_cambiar_password:
        raise ErrorMotoStock(
            "CAMBIO_PASSWORD_REQUERIDO",
            "Cambia la contraseña temporal antes de continuar.",
            status_code=403,
        )
    return contexto


@dataclass(frozen=True)
class CabecerasComerciales:
    """Sobre de una mutación comercial REST (D11 y ADR-0004)."""

    clave: uuid.UUID
    version: int
    generacion: uuid.UUID


def exigir_headers_comerciales(
    idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
    control_version: str | None = Header(default=None, alias="X-Control-Version"),
    generacion_servidor: str | None = Header(default=None, alias="X-Generacion-Servidor"),
) -> CabecerasComerciales:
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
    if not generacion_servidor:
        raise ErrorMotoStock(
            "FALTA_GENERACION_SERVIDOR",
            "Falta la cabecera X-Generacion-Servidor.",
            status_code=422,
        )
    try:
        generacion = uuid.UUID(generacion_servidor)
    except ValueError as exc:
        raise ErrorMotoStock(
            "GENERACION_SERVIDOR_INVALIDA",
            "X-Generacion-Servidor debe ser un UUID.",
            status_code=422,
        ) from exc
    return CabecerasComerciales(clave=clave, version=version, generacion=generacion)


def validar_generacion(control: ControlOperativo, generacion: uuid.UUID) -> None:
    """ADR-0004: tras restaurar un backup, una época numérica recuperada no vale."""
    if control.generacion_servidor != generacion:
        raise ErrorAutoridad(
            "GENERACION_OBSOLETA",
            "El servidor fue restaurado; vuelve a iniciar sesión y sincronizar.",
            detalles={"generacion_servidor": str(control.generacion_servidor)},
        )


TOLERANCIA_FECHA_ONLINE = timedelta(minutes=10)


def validar_fecha_online(contenido: dict[str, Any]) -> None:
    """H-19: en una mutación REST (online) la fecha de negocio es la del servidor.

    El cliente puede enviarla, pero no puede desviarse más de la tolerancia: no se
    corrige en silencio (docs/04). La fecha del dispositivo solo vale en push offline.
    """
    valor = contenido.get("fecha")
    if valor is None:
        return
    fecha = valor if isinstance(valor, datetime) else datetime.fromisoformat(str(valor))
    if fecha.tzinfo is None:
        raise ErrorMotoStock(
            "FECHA_SIN_ZONA", "La fecha debe incluir zona horaria.", status_code=422
        )
    desvio = abs(fecha - _ahora())
    if desvio > TOLERANCIA_FECHA_ONLINE:
        raise ErrorMotoStock(
            "FECHA_FUERA_DE_TOLERANCIA",
            "La fecha del equipo difiere de la del servidor; revisa el reloj.",
            status_code=422,
            detalles={
                "fecha_servidor": _ahora().isoformat(),
                "tolerancia_segundos": int(TOLERANCIA_FECHA_ONLINE.total_seconds()),
            },
        )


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
    control: ControlOperativo,
    contexto: Contexto,
    version: int,
    generacion: uuid.UUID,
    *,
    es_push: bool = False,
) -> None:
    dispositivo = contexto.dispositivo
    validar_generacion(control, generacion)
    if control.estado == "UNASSIGNED":
        # ADR-0006: la autoridad inicial solo se obtiene con /control/activate-inicial.
        raise ErrorAutoridad(
            "SIN_AUTORIDAD",
            "Ningún dispositivo tiene autoridad; activa el control inicial.",
            detalles={"version_control": control.version_control},
        )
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
    encolar_cambio(sesion, entidad, entidad_id, contenido, control.ultimo_cursor)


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
        generacion: uuid.UUID,
        secuencia_local: int | None = None,
        validar_fecha: bool = False,
    ) -> None:
        self.contexto = contexto
        self.generacion = generacion
        self.validar_fecha = validar_fecha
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
        if self.validar_fecha:
            # Después del recibo: un reintento tardío de la misma operación devuelve su
            # resultado aunque su fecha ya quede fuera de tolerancia.
            validar_fecha_online(self.contenido)
        validar_autoridad(
            self.control,
            self.contexto,
            self.version_control,
            self.generacion,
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
