"""Endpoint WebSocket `/api/v1/ws` (docs/06).

- Autenticación Bearer en el handshake (cabecera Authorization), nunca en la URL.
- Una conexión lógica por dispositivo; la nueva reemplaza a la anterior.
- Mensajes JSON de hasta 16 KiB con sobre estricto; límite de frecuencia por conexión.
- Heartbeat: el cliente envía `ping` al menos cada 30 s; sin tráfico en 90 s se cierra.
- La sesión se revalida periódicamente y se cierra al revocarla (logout, revocación
  de dispositivo, cambio de contraseña).
- El trabajo de base de datos corre en el threadpool con una sesión propia por mensaje.
"""

from __future__ import annotations

import asyncio
import json
import logging
import time
import uuid
from collections.abc import Callable
from dataclasses import dataclass
from typing import Any, Literal

import anyio
from fastapi import APIRouter, WebSocket, WebSocketDisconnect
from pydantic import BaseModel, ConfigDict, Field, ValidationError
from starlette.concurrency import run_in_threadpool

from app.core.db import get_session_factory
from app.core.errors import ErrorMotoStock
from app.core.operaciones import validar_token
from app.realtime import escaner
from app.realtime.hub import Conexion, hub, sobre

logger = logging.getLogger("motostock.realtime")
router = APIRouter()

LIMITE_BYTES = 16 * 1024
TIMEOUT_INACTIVIDAD_S = 90.0
REVALIDAR_CADA_S = 30.0
CAPACIDAD_RAFAGA = 30
RECARGA_POR_S = 10.0
MAX_EXCESOS = 20

CIERRE_NO_AUTENTICADO = 4401
CIERRE_PASSWORD_TEMPORAL = 4403
CIERRE_INACTIVIDAD = 4408
CIERRE_POLITICA = 1008
CIERRE_DEMASIADO_GRANDE = 1009


class SobreEntrante(BaseModel):
    model_config = ConfigDict(extra="forbid")
    version: Literal[1]
    evento: str = Field(min_length=1, max_length=40)
    id_evento: uuid.UUID
    sesion_id: uuid.UUID | None = None
    datos: dict[str, Any] = Field(default_factory=dict)


@dataclass(frozen=True)
class Identidad:
    sesion_id: uuid.UUID
    usuario_id: uuid.UUID
    dispositivo_id: uuid.UUID
    tipo: str
    debe_cambiar_password: bool


class Cubeta:
    """Token bucket simple por conexión."""

    def __init__(self) -> None:
        self.fichas = float(CAPACIDAD_RAFAGA)
        self.instante = time.monotonic()

    def consumir(self) -> bool:
        ahora = time.monotonic()
        self.fichas = min(CAPACIDAD_RAFAGA, self.fichas + (ahora - self.instante) * RECARGA_POR_S)
        self.instante = ahora
        if self.fichas < 1:
            return False
        self.fichas -= 1
        return True


def _token(websocket: WebSocket) -> str | None:
    cabecera = websocket.headers.get("authorization", "")
    esquema, _, valor = cabecera.partition(" ")
    if esquema.lower() != "bearer" or not valor.strip():
        return None
    return valor.strip()


def _autenticar(token: str) -> Identidad:
    with get_session_factory()() as sesion:
        contexto = validar_token(sesion, token)
        identidad = Identidad(
            sesion_id=contexto.sesion_actual.id,
            usuario_id=contexto.usuario.id,
            dispositivo_id=contexto.dispositivo.id,
            tipo=contexto.dispositivo.tipo,
            debe_cambiar_password=contexto.usuario.debe_cambiar_password,
        )
        sesion.commit()
        return identidad


def _sigue_vigente(token: str, identidad: Identidad) -> bool:
    try:
        return _autenticar(token).sesion_id == identidad.sesion_id
    except ErrorMotoStock:
        return False


def _pausar(dispositivo_id: uuid.UUID) -> None:
    with get_session_factory()() as sesion:
        escaner.pausar_por_desconexion(sesion, dispositivo_id)


Manejador = Callable[..., list[escaner.Envio]]

_MANEJADORES: dict[str, Manejador] = {
    "scanner.start": escaner.iniciar,
    "scanner.ready": escaner.listo,
    "scanner.busy": escaner.ocupado,
    "scanner.ack": escaner.confirmar_lectura,
    "scanner.stop": escaner.detener,
}


def _procesar(identidad: Identidad, entrante: SobreEntrante) -> list[escaner.Envio]:
    emisor = escaner.Emisor(identidad.dispositivo_id, identidad.tipo)
    with get_session_factory()() as sesion:
        try:
            if entrante.evento == "scanner.barcode":
                return escaner.lectura(
                    sesion, emisor, entrante.id_evento, entrante.datos, entrante.sesion_id
                )
            return _MANEJADORES[entrante.evento](sesion, emisor, entrante.datos, entrante.sesion_id)
        except Exception:
            sesion.rollback()
            raise


def _error(codigo: str, mensaje: str, referencia: uuid.UUID | str | None = None) -> dict[str, Any]:
    datos: dict[str, Any] = {"codigo": codigo, "mensaje": mensaje}
    if referencia is not None:
        datos["id_evento_referencia"] = str(referencia)
    return sobre("error", datos)


async def _despachar(
    conexion: Conexion, envios: list[escaner.Envio], referencia: uuid.UUID
) -> None:
    for envio in envios:
        if envio.destino == conexion.dispositivo_id:
            await conexion.enviar(envio.mensaje)
            continue
        entregado = await hub.enviar_a(envio.destino, envio.mensaje)
        if not entregado and envio.mensaje["evento"] != "scanner.stopped":
            await conexion.enviar(
                _error(
                    "DESTINO_NO_CONECTADO",
                    "El otro dispositivo no está conectado; reintenta cuando vuelva.",
                    referencia,
                )
            )


async def _atender(conexion: Conexion, identidad: Identidad, texto: str) -> None:
    try:
        entrante = SobreEntrante.model_validate(json.loads(texto))
    except (ValueError, ValidationError):
        await conexion.enviar(_error("MENSAJE_INVALIDO", "El mensaje no cumple el sobre."))
        return
    if entrante.evento == "ping":
        await conexion.enviar(sobre("pong", {"id_evento_referencia": str(entrante.id_evento)}))
        return
    if entrante.evento != "scanner.barcode" and entrante.evento not in _MANEJADORES:
        await conexion.enviar(
            _error("EVENTO_DESCONOCIDO", "Evento no admitido.", entrante.id_evento)
        )
        return
    try:
        envios = await run_in_threadpool(_procesar, identidad, entrante)
    except escaner.ErrorEscaner as exc:
        await conexion.enviar(_error(exc.codigo, exc.mensaje, entrante.id_evento))
        return
    except Exception:
        logger.exception("ws_error_interno", extra={"evento": entrante.evento})
        await conexion.enviar(
            _error("ERROR_INTERNO", "Ocurrió un error interno.", entrante.id_evento)
        )
        return
    await _despachar(conexion, envios, entrante.id_evento)


async def _bucle(
    websocket: WebSocket, conexion: Conexion, identidad: Identidad, token: str
) -> None:
    cubeta = Cubeta()
    excesos = 0
    ultima_validacion = time.monotonic()
    while True:
        try:
            mensaje = await asyncio.wait_for(websocket.receive(), timeout=TIMEOUT_INACTIVIDAD_S)
        except TimeoutError:
            await websocket.close(code=CIERRE_INACTIVIDAD)
            return
        if mensaje["type"] == "websocket.disconnect":
            return
        texto = mensaje.get("text")
        if texto is None:
            await websocket.close(code=CIERRE_POLITICA)
            return
        if len(texto.encode("utf-8")) > LIMITE_BYTES:
            await websocket.close(code=CIERRE_DEMASIADO_GRANDE)
            return
        if time.monotonic() - ultima_validacion >= REVALIDAR_CADA_S:
            if not await run_in_threadpool(_sigue_vigente, token, identidad):
                await hub.cerrar(conexion, "SESION_NO_VIGENTE")
                return
            ultima_validacion = time.monotonic()
        if not cubeta.consumir():
            excesos += 1
            if excesos >= MAX_EXCESOS:
                await websocket.close(code=CIERRE_POLITICA)
                return
            await conexion.enviar(_error("DEMASIADOS_MENSAJES", "Reduce la frecuencia."))
            continue
        await _atender(conexion, identidad, texto)


@router.websocket("/ws")
async def websocket_endpoint(websocket: WebSocket) -> None:
    # Se acepta antes de rechazar: así el cliente recibe el código de cierre
    # (4401/4403) en lugar de un 403 HTTP indistinguible.
    await websocket.accept()
    token = _token(websocket)
    if token is None:
        await websocket.close(code=CIERRE_NO_AUTENTICADO)
        return
    try:
        identidad = await run_in_threadpool(_autenticar, token)
    except ErrorMotoStock:
        await websocket.close(code=CIERRE_NO_AUTENTICADO)
        return
    if identidad.debe_cambiar_password:
        await websocket.close(code=CIERRE_PASSWORD_TEMPORAL)
        return
    conexion = Conexion(
        websocket=websocket,
        dispositivo_id=identidad.dispositivo_id,
        usuario_id=identidad.usuario_id,
        sesion_id=identidad.sesion_id,
        tipo=identidad.tipo,
    )
    await hub.registrar(conexion)
    await hub.difundir(
        None,
        sobre(
            "device.connected",
            {
                "dispositivo_id": str(identidad.dispositivo_id),
                "tipo": identidad.tipo,
                "estado": "CONECTADO",
            },
        ),
        excepto=identidad.dispositivo_id,
    )
    try:
        await _bucle(websocket, conexion, identidad, token)
    except WebSocketDisconnect:
        pass
    finally:
        # Protegido de la cancelación: la pausa de la sesión de escaneo y el aviso de
        # desconexión deben completarse aunque la tarea se cancele al cerrar.
        with anyio.CancelScope(shield=True):
            await _al_desconectar(conexion, identidad)


async def _al_desconectar(conexion: Conexion, identidad: Identidad) -> None:
    if not hub.retirar(conexion):
        return  # reemplazada por una conexión nueva del mismo dispositivo
    try:
        await run_in_threadpool(_pausar, identidad.dispositivo_id)
    except Exception:
        logger.exception("ws_pausa_fallida")
    await hub.difundir(
        None,
        sobre(
            "device.disconnected",
            {"dispositivo_id": str(identidad.dispositivo_id), "estado": "DESCONECTADO"},
        ),
    )
