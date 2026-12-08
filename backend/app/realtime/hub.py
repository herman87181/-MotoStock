"""Registro de conexiones WebSocket y publicación de eventos (docs/06).

Proceso único FastAPI: el registro vive en memoria del proceso. No es fuente de
verdad: los clientes recuperan el estado por REST si pierden un evento. Con varios
workers habría que sustituirlo por un canal compartido (fuera del MVP).

Las rutas REST son síncronas y corren en el threadpool; publican con
`publicar_desde_hilo`, que agenda el envío en el bucle de eventos sin bloquear.
"""

from __future__ import annotations

import asyncio
import contextlib
import logging
import uuid
from dataclasses import dataclass, field
from typing import Any

from fastapi import WebSocket

logger = logging.getLogger("motostock.realtime")

CIERRE_REEMPLAZADA = 4000
CIERRE_SESION_REVOCADA = 4001


def sobre(evento: str, datos: dict[str, Any], sesion_id: uuid.UUID | None = None) -> dict[str, Any]:
    mensaje: dict[str, Any] = {
        "version": 1,
        "evento": evento,
        "id_evento": str(uuid.uuid4()),
        "datos": datos,
    }
    if sesion_id is not None:
        mensaje["sesion_id"] = str(sesion_id)
    return mensaje


@dataclass(eq=False)
class Conexion:
    websocket: WebSocket
    dispositivo_id: uuid.UUID
    usuario_id: uuid.UUID
    sesion_id: uuid.UUID
    tipo: str
    bloqueo: asyncio.Lock = field(default_factory=asyncio.Lock)

    async def enviar(self, mensaje: dict[str, Any]) -> None:
        async with self.bloqueo:
            await self.websocket.send_json(mensaje)


class Hub:
    """Una conexión lógica por dispositivo; la nueva reemplaza a la anterior."""

    def __init__(self) -> None:
        self._conexiones: dict[uuid.UUID, Conexion] = {}
        self._bucle: asyncio.AbstractEventLoop | None = None

    def conectado(self, dispositivo_id: uuid.UUID) -> bool:
        return dispositivo_id in self._conexiones

    async def registrar(self, conexion: Conexion) -> None:
        self._bucle = asyncio.get_running_loop()
        anterior = self._conexiones.get(conexion.dispositivo_id)
        self._conexiones[conexion.dispositivo_id] = conexion
        if anterior is not None and anterior is not conexion:
            with contextlib.suppress(Exception):
                await anterior.websocket.close(code=CIERRE_REEMPLAZADA)

    def retirar(self, conexion: Conexion) -> bool:
        """Retira la conexión si sigue siendo la vigente del dispositivo."""
        if self._conexiones.get(conexion.dispositivo_id) is conexion:
            del self._conexiones[conexion.dispositivo_id]
            return True
        return False

    async def enviar_a(self, dispositivo_id: uuid.UUID, mensaje: dict[str, Any]) -> bool:
        conexion = self._conexiones.get(dispositivo_id)
        if conexion is None:
            return False
        try:
            await conexion.enviar(mensaje)
            return True
        except Exception:  # conexión rota: el cliente se recupera por REST
            logger.info("envio_ws_fallido", extra={"evento": mensaje.get("evento")})
            return False

    async def difundir(
        self,
        usuario_id: uuid.UUID | None,
        mensaje: dict[str, Any],
        *,
        excepto: uuid.UUID | None = None,
    ) -> None:
        destinos = [
            c.dispositivo_id
            for c in list(self._conexiones.values())
            if (usuario_id is None or c.usuario_id == usuario_id) and c.dispositivo_id != excepto
        ]
        for dispositivo_id in destinos:
            await self.enviar_a(dispositivo_id, mensaje)

    def coincidentes(
        self,
        *,
        sesion_id: uuid.UUID | None = None,
        dispositivo_id: uuid.UUID | None = None,
        usuario_id: uuid.UUID | None = None,
    ) -> list[Conexion]:
        return [
            c
            for c in list(self._conexiones.values())
            if (sesion_id is not None and c.sesion_id == sesion_id)
            or (dispositivo_id is not None and c.dispositivo_id == dispositivo_id)
            or (usuario_id is not None and c.usuario_id == usuario_id)
        ]

    async def cerrar(self, conexion: Conexion, motivo: str) -> None:
        """Avisa con un motivo genérico y cierra; el cliente vuelve a autenticarse."""
        # Si el aviso falla (socket roto), el cierre se intenta igual.
        with contextlib.suppress(Exception):
            await conexion.enviar(sobre("session.revoked", {"motivo": motivo}))
        with contextlib.suppress(Exception):
            await conexion.websocket.close(code=CIERRE_SESION_REVOCADA)
        self.retirar(conexion)

    async def revocar(
        self,
        *,
        sesion_id: uuid.UUID | None = None,
        dispositivo_id: uuid.UUID | None = None,
        usuario_id: uuid.UUID | None = None,
    ) -> None:
        for conexion in self.coincidentes(
            sesion_id=sesion_id, dispositivo_id=dispositivo_id, usuario_id=usuario_id
        ):
            await self.cerrar(conexion, "SESION_NO_VIGENTE")

    def publicar_desde_hilo(self, usuario_id: uuid.UUID | None, mensaje: dict[str, Any]) -> None:
        """Publica tras un commit hecho en una ruta síncrona. Nunca bloquea ni falla
        la operación comercial: un evento perdido se recupera por REST."""
        bucle = self._bucle
        if bucle is None or bucle.is_closed() or not self._conexiones:
            return
        try:
            asyncio.run_coroutine_threadsafe(self.difundir(usuario_id, mensaje), bucle)
        except RuntimeError:
            logger.info("publicacion_ws_omitida", extra={"evento": mensaje.get("evento")})

    def revocar_desde_hilo(
        self,
        *,
        sesion_id: uuid.UUID | None = None,
        dispositivo_id: uuid.UUID | None = None,
        usuario_id: uuid.UUID | None = None,
    ) -> None:
        bucle = self._bucle
        if bucle is None or bucle.is_closed() or not self._conexiones:
            return
        with contextlib.suppress(RuntimeError):
            asyncio.run_coroutine_threadsafe(
                self.revocar(
                    sesion_id=sesion_id, dispositivo_id=dispositivo_id, usuario_id=usuario_id
                ),
                bucle,
            )


hub = Hub()
