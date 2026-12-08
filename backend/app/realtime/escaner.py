"""Sesiones de escáner remoto y deduplicación de lecturas (docs/06).

Funciones síncronas (corren en el threadpool) que validan, persisten y devuelven
los envíos a realizar. Ninguna toca inventario ni ventas: el escáner solo transporta
lecturas; la PC decide y confirma por REST (AGENTS.md).

Máquina de estados: SOLICITADA → ACTIVA (móvil listo) o CERRADA (rechazo,
vencimiento); ACTIVA → PAUSADA al desconectarse cualquiera de los dos; PAUSADA →
SOLICITADA solo si la PC la reanuda con la misma sesión y el mismo contexto;
cualquier estado → CERRADA al detener, revocar o vencer.
"""

from __future__ import annotations

import hashlib
import json
import uuid
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field, ValidationError
from sqlalchemy import or_, select
from sqlalchemy.orm import Session

from app.core.codigos import FORMATOS, limpiar_transporte
from app.models.control import ControlOperativo, EventoEscaner, SesionEscaner, Vinculacion
from app.realtime.hub import sobre

DURACION_SESION = timedelta(minutes=30)
CONTEXTOS_QUE_MUTAN = {"VENTA", "ENTRADA", "CONTEO", "REGISTRO"}
Contexto = Literal["VENTA", "ENTRADA", "CONTEO", "CONSULTA", "REGISTRO"]
ResultadoAck = Literal["ACEPTADO", "DESCONOCIDO", "INACTIVO", "STOCK_INSUFICIENTE", "ERROR"]


class ErrorEscaner(Exception):
    def __init__(self, codigo: str, mensaje: str) -> None:
        super().__init__(mensaje)
        self.codigo = codigo
        self.mensaje = mensaje


@dataclass(frozen=True)
class Envio:
    destino: uuid.UUID
    mensaje: dict[str, Any]


@dataclass(frozen=True)
class Emisor:
    dispositivo_id: uuid.UUID
    tipo: str


class DatosInicio(BaseModel):
    model_config = ConfigDict(extra="forbid")
    operacion_cliente_id: uuid.UUID
    contexto: Contexto


class DatosListo(BaseModel):
    model_config = ConfigDict(extra="forbid")
    camara_permitida: bool = True
    modo_lector: bool = True


class DatosMotivo(BaseModel):
    model_config = ConfigDict(extra="forbid")
    motivo: str = Field(default="SIN_MOTIVO", min_length=1, max_length=200)


class DatosLectura(BaseModel):
    model_config = ConfigDict(extra="forbid")
    codigo: str = Field(min_length=1, max_length=128)
    formato: str = Field(min_length=1, max_length=20)


class DatosAck(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id_evento_escaneo: uuid.UUID
    resultado: ResultadoAck
    producto_id: uuid.UUID | None = None
    mensaje: str | None = Field(default=None, max_length=300)


def _ahora() -> datetime:
    return datetime.now(UTC)


def _validar[M: BaseModel](modelo: type[M], datos: dict[str, Any]) -> M:
    try:
        return modelo.model_validate(datos)
    except ValidationError as exc:
        raise ErrorEscaner("DATOS_INVALIDOS", "Los datos del evento no son válidos.") from exc


def _vinculacion(sesion: Session, emisor: Emisor) -> Vinculacion:
    vinculacion = sesion.scalar(
        select(Vinculacion).where(
            Vinculacion.revocado_en.is_(None),
            or_(
                Vinculacion.movil_id == emisor.dispositivo_id,
                Vinculacion.desktop_id == emisor.dispositivo_id,
            ),
        )
    )
    if vinculacion is None:
        raise ErrorEscaner("SIN_VINCULO", "No hay un vínculo activo entre PC y móvil.")
    return vinculacion


def _par(vinculacion: Vinculacion) -> tuple[uuid.UUID, uuid.UUID]:
    return vinculacion.desktop_id, vinculacion.movil_id


def _sesion_abierta(
    sesion: Session, vinculacion: Vinculacion, sesion_id: uuid.UUID | None
) -> SesionEscaner:
    if sesion_id is None:
        raise ErrorEscaner("SESION_REQUERIDA", "El evento requiere sesion_id.")
    registro = sesion.execute(
        select(SesionEscaner)
        .where(SesionEscaner.id == sesion_id)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).scalar_one_or_none()
    if registro is None or registro.vinculacion_id != vinculacion.id:
        raise ErrorEscaner("SESION_NO_EXISTE", "La sesión de escaneo no existe.")
    if registro.estado == "CERRADA":
        raise ErrorEscaner("SESION_CERRADA", "La sesión de escaneo está cerrada.")
    return registro


def _cerrar(registro: SesionEscaner) -> None:
    registro.estado = "CERRADA"
    registro.finalizado_en = _ahora()


def _vencida(sesion: Session, registro: SesionEscaner, vinculacion: Vinculacion) -> list[Envio]:
    """Cierra una sesión vencida y devuelve los avisos; vacío si sigue vigente."""
    if registro.vence_en > _ahora():
        return []
    _cerrar(registro)
    sesion.commit()
    aviso = sobre("scanner.stopped", {"motivo": "VENCIDA"}, registro.id)
    return [Envio(d, aviso) for d in _par(vinculacion)]


def _detenidas(sesion: Session, vinculacion: Vinculacion, motivo: str) -> list[Envio]:
    envios: list[Envio] = []
    abiertas = sesion.scalars(
        select(SesionEscaner)
        .where(SesionEscaner.vinculacion_id == vinculacion.id, SesionEscaner.estado != "CERRADA")
        .with_for_update()
    ).all()
    for registro in abiertas:
        _cerrar(registro)
        aviso = sobre("scanner.stopped", {"motivo": motivo}, registro.id)
        envios.extend(Envio(d, aviso) for d in _par(vinculacion))
    return envios


def iniciar(
    sesion: Session, emisor: Emisor, datos: dict[str, Any], sesion_id: uuid.UUID | None
) -> list[Envio]:
    if emisor.tipo != "DESKTOP":
        raise ErrorEscaner("SOLO_PC", "Solo la PC solicita el lector remoto.")
    entrada = _validar(DatosInicio, datos)
    vinculacion = _vinculacion(sesion, emisor)
    if entrada.contexto in CONTEXTOS_QUE_MUTAN:
        control = sesion.get(ControlOperativo, 1)
        if (
            control is None
            or control.estado != "DESKTOP_ACTIVE"
            or control.dispositivo_autorizado_id != emisor.dispositivo_id
        ):
            raise ErrorEscaner(
                "SIN_AUTORIDAD",
                "Esta PC no tiene la autoridad para un contexto que modifica datos.",
            )
    envios: list[Envio] = []
    registro: SesionEscaner | None = None
    if sesion_id is not None:
        # Reanudación tras desconexión: misma sesión y mismo contexto (carrito).
        candidato = _sesion_abierta(sesion, vinculacion, sesion_id)
        envios.extend(_vencida(sesion, candidato, vinculacion))
        if envios:
            raise ErrorEscaner("SESION_VENCIDA", "La sesión venció; inicia una nueva.")
        if candidato.operacion_cliente_id != entrada.operacion_cliente_id:
            raise ErrorEscaner(
                "CONTEXTO_DISTINTO", "La sesión pertenece a otro carrito; inicia una nueva."
            )
        registro = candidato
        if registro.estado == "PAUSADA":
            registro.estado = "SOLICITADA"
    else:
        envios.extend(_detenidas(sesion, vinculacion, "REEMPLAZADA"))
        sesion.flush()
        registro = SesionEscaner(
            vinculacion_id=vinculacion.id,
            operacion_cliente_id=entrada.operacion_cliente_id,
            estado="SOLICITADA",
            vence_en=_ahora() + DURACION_SESION,
        )
        sesion.add(registro)
    sesion.flush()
    sesion.commit()
    escritorio, movil = _par(vinculacion)
    datos_sesion = {
        "operacion_cliente_id": str(registro.operacion_cliente_id),
        "contexto": entrada.contexto,
        "estado": registro.estado,
        "vence_en": registro.vence_en.isoformat(),
    }
    envios.append(Envio(escritorio, sobre("scanner.started", datos_sesion, registro.id)))
    envios.append(Envio(movil, sobre("scanner.start", datos_sesion, registro.id)))
    return envios


def listo(
    sesion: Session, emisor: Emisor, datos: dict[str, Any], sesion_id: uuid.UUID | None
) -> list[Envio]:
    if emisor.tipo != "MOBILE":
        raise ErrorEscaner("SOLO_MOVIL", "Solo el móvil confirma el lector.")
    entrada = _validar(DatosListo, datos)
    vinculacion = _vinculacion(sesion, emisor)
    registro = _sesion_abierta(sesion, vinculacion, sesion_id)
    vencida = _vencida(sesion, registro, vinculacion)
    if vencida:
        return vencida
    if registro.estado == "PAUSADA":
        raise ErrorEscaner("REANUDACION_PENDIENTE", "La PC debe confirmar la reanudación.")
    registro.estado = "ACTIVA"
    sesion.commit()
    aviso = sobre("scanner.ready", entrada.model_dump(), registro.id)
    return [Envio(vinculacion.desktop_id, aviso)]


def ocupado(
    sesion: Session, emisor: Emisor, datos: dict[str, Any], sesion_id: uuid.UUID | None
) -> list[Envio]:
    if emisor.tipo != "MOBILE":
        raise ErrorEscaner("SOLO_MOVIL", "Solo el móvil informa que está ocupado.")
    entrada = _validar(DatosMotivo, datos)
    vinculacion = _vinculacion(sesion, emisor)
    registro = _sesion_abierta(sesion, vinculacion, sesion_id)
    # El móvil no se fuerza a cambiar de modo (carrito activo, PIN, permisos).
    _cerrar(registro)
    sesion.commit()
    return [Envio(vinculacion.desktop_id, sobre("scanner.busy", entrada.model_dump(), registro.id))]


def _hash_lectura(codigo: str, formato: str) -> str:
    canonico = json.dumps({"codigo": codigo, "formato": formato}, sort_keys=True)
    return hashlib.sha256(canonico.encode("utf-8")).hexdigest()


def lectura(
    sesion: Session,
    emisor: Emisor,
    id_evento: uuid.UUID,
    datos: dict[str, Any],
    sesion_id: uuid.UUID | None,
) -> list[Envio]:
    """Una lectura intencional con ID estable: se persiste y se reenvía a la PC.

    El mismo ID con el mismo contenido nunca crea otra lectura: si ya tiene ACK se
    devuelve el ACK guardado (ACK perdido); si sigue pendiente se reenvía a la PC, que
    deduplica por ID. El mismo ID con otro contenido se rechaza.
    """
    if emisor.tipo != "MOBILE":
        raise ErrorEscaner("SOLO_MOVIL", "Solo el móvil envía lecturas.")
    entrada = _validar(DatosLectura, datos)
    codigo = limpiar_transporte(entrada.codigo)
    if not codigo or entrada.formato not in FORMATOS:
        raise ErrorEscaner("LECTURA_INVALIDA", "Código o formato no válido.")
    vinculacion = _vinculacion(sesion, emisor)
    registro = _sesion_abierta(sesion, vinculacion, sesion_id)
    vencida = _vencida(sesion, registro, vinculacion)
    if vencida:
        return vencida
    huella = _hash_lectura(codigo, entrada.formato)
    existente = sesion.get(EventoEscaner, id_evento)
    if existente is not None:
        if existente.sesion_id != registro.id or existente.hash_contenido != huella:
            raise ErrorEscaner("EVENTO_CONFLICTO", "El ID de lectura ya se usó con otro contenido.")
        if existente.estado != "PENDIENTE" and existente.resultado is not None:
            return [
                Envio(
                    vinculacion.movil_id,
                    sobre("scanner.ack", existente.resultado, registro.id),
                )
            ]
    else:
        if registro.estado != "ACTIVA":
            raise ErrorEscaner("SESION_NO_ACTIVA", "El lector no está activo en esta sesión.")
        sesion.add(
            EventoEscaner(
                id=id_evento,
                sesion_id=registro.id,
                codigo=codigo,
                formato=entrada.formato,
                estado="PENDIENTE",
                hash_contenido=huella,
            )
        )
        sesion.commit()
    mensaje = {
        "version": 1,
        "evento": "scanner.barcode",
        "id_evento": str(id_evento),
        "sesion_id": str(registro.id),
        "datos": {"codigo": codigo, "formato": entrada.formato},
    }
    return [Envio(vinculacion.desktop_id, mensaje)]


def confirmar_lectura(
    sesion: Session, emisor: Emisor, datos: dict[str, Any], sesion_id: uuid.UUID | None
) -> list[Envio]:
    if emisor.tipo != "DESKTOP":
        raise ErrorEscaner("SOLO_PC", "Solo la PC confirma lecturas.")
    entrada = _validar(DatosAck, datos)
    vinculacion = _vinculacion(sesion, emisor)
    registro = _sesion_abierta(sesion, vinculacion, sesion_id)
    evento = sesion.execute(
        select(EventoEscaner)
        .where(EventoEscaner.id == entrada.id_evento_escaneo)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).scalar_one_or_none()
    if evento is None or evento.sesion_id != registro.id:
        raise ErrorEscaner("EVENTO_NO_EXISTE", "La lectura no pertenece a esta sesión.")
    resultado = entrada.model_dump(mode="json", exclude_none=True)
    if evento.estado == "PENDIENTE":
        evento.estado = "ACEPTADO" if entrada.resultado == "ACEPTADO" else "RECHAZADO"
        evento.resultado = resultado
        evento.confirmado_en = _ahora()
        sesion.commit()
    # Un ACK repetido reenvía el resultado guardado; nunca cambia el terminal.
    return [Envio(vinculacion.movil_id, sobre("scanner.ack", evento.resultado or {}, registro.id))]


def detener(
    sesion: Session, emisor: Emisor, datos: dict[str, Any], sesion_id: uuid.UUID | None
) -> list[Envio]:
    entrada = _validar(DatosMotivo, datos)
    vinculacion = _vinculacion(sesion, emisor)
    registro = _sesion_abierta(sesion, vinculacion, sesion_id)
    _cerrar(registro)
    sesion.commit()
    aviso = sobre("scanner.stopped", {"motivo": entrada.motivo}, registro.id)
    return [Envio(d, aviso) for d in _par(vinculacion)]


def pausar_por_desconexion(sesion: Session, dispositivo_id: uuid.UUID) -> None:
    """Al perder la conexión, una sesión abierta queda PAUSADA (no se reanuda sola)."""
    vinculacion = sesion.scalar(
        select(Vinculacion).where(
            Vinculacion.revocado_en.is_(None),
            or_(Vinculacion.movil_id == dispositivo_id, Vinculacion.desktop_id == dispositivo_id),
        )
    )
    if vinculacion is None:
        return
    for registro in sesion.scalars(
        select(SesionEscaner)
        .where(
            SesionEscaner.vinculacion_id == vinculacion.id,
            SesionEscaner.estado.in_(("SOLICITADA", "ACTIVA")),
        )
        .with_for_update()
    ).all():
        registro.estado = "PAUSADA"
    sesion.commit()
