"""WebSocket, escáner remoto y notificaciones post-commit (docs/06, fase 7).

Usan `cliente_real`: el endpoint WebSocket abre sus propias sesiones de base de datos
y no ve el savepoint del cliente normal.
"""

from __future__ import annotations

import json
import uuid
from collections.abc import Iterator
from contextlib import contextmanager
from typing import Any

import anyio
import pytest
from app.core.db import get_engine
from fastapi.testclient import TestClient
from sqlalchemy import text
from starlette.testclient import WebSocketTestSession
from starlette.websockets import WebSocketDisconnect

from tests.integration.apoyo import (
    auth,
    cabeceras,
    crear_categoria,
    crear_producto,
    iniciar_sesion,
)

API = "/api/v1"
pytestmark = pytest.mark.integration


def escalar(sql: str, **parametros: Any) -> Any:
    with get_engine().connect() as conexion:
        return conexion.execute(text(sql), parametros).scalar_one()


def recibir(ws: WebSocketTestSession, timeout: float = 5.0) -> dict[str, Any]:
    """Recibe un mensaje con plazo, para que una regresión no cuelgue la suite."""

    async def _recibir() -> Any:
        with anyio.fail_after(timeout):
            return await ws._send_rx.receive()

    mensaje = ws.portal.call(_recibir)
    ws._raise_on_close(mensaje)
    resultado: dict[str, Any] = json.loads(mensaje["text"])
    return resultado


def esperar(ws: WebSocketTestSession, evento: str) -> dict[str, Any]:
    """Descarta avisos de presencia u otros hasta encontrar el evento pedido."""
    for _ in range(20):
        mensaje = recibir(ws)
        if mensaje["evento"] == evento:
            return mensaje
    raise AssertionError(f"no llegó {evento}")


def enviar(
    ws: WebSocketTestSession,
    evento: str,
    datos: dict[str, Any] | None = None,
    *,
    sesion_id: str | None = None,
    id_evento: str | None = None,
) -> str:
    identificador = id_evento or str(uuid.uuid4())
    sobre: dict[str, Any] = {
        "version": 1,
        "evento": evento,
        "id_evento": identificador,
        "datos": datos or {},
    }
    if sesion_id is not None:
        sobre["sesion_id"] = sesion_id
    ws.send_text(json.dumps(sobre))
    return identificador


def vincular(cliente: TestClient, pc: dict[str, Any], movil: dict[str, Any]) -> None:
    token = cliente.post(f"{API}/dispositivos/vinculaciones/token", headers=auth(pc)).json()[
        "token"
    ]
    respuesta = cliente.post(
        f"{API}/dispositivos/vinculaciones/confirmar", json={"token": token}, headers=auth(movil)
    )
    assert respuesta.status_code == 200, respuesta.text


@contextmanager
def conectar(cliente: TestClient, sesion: dict[str, Any]) -> Iterator[WebSocketTestSession]:
    """Conecta y espera el `pong`: el servidor solo atiende mensajes después de
    registrar la conexión, así la prueba no compite con el registro."""
    with cliente.websocket_connect(f"{API}/ws", headers=auth(sesion)) as ws:
        enviar(ws, "ping")
        esperar(ws, "pong")
        yield ws


def codigo_de_rechazo(cliente: TestClient, cabeceras_ws: dict[str, str]) -> int:
    """El servidor acepta y cierra con un código propio (ADR-0007)."""
    with (
        cliente.websocket_connect(f"{API}/ws", headers=cabeceras_ws) as ws,
        pytest.raises(WebSocketDisconnect) as rechazo,
    ):
        recibir(ws)
    return rechazo.value.code


def test_handshake_exige_bearer_y_sobre_estricto(cliente_real: TestClient) -> None:
    pc = iniciar_sesion(cliente_real)

    assert codigo_de_rechazo(cliente_real, {}) == 4401
    assert codigo_de_rechazo(cliente_real, {"Authorization": "Bearer no-es-un-token"}) == 4401

    with conectar(cliente_real, pc) as ws:
        ping = enviar(ws, "ping")
        pong = recibir(ws)
        assert pong["evento"] == "pong"
        assert pong["datos"] == {"id_evento_referencia": ping}
        ws.send_text("no es json")
        assert recibir(ws)["datos"]["codigo"] == "MENSAJE_INVALIDO"
        ws.send_text(json.dumps({"version": 2, "evento": "ping", "id_evento": str(uuid.uuid4())}))
        assert recibir(ws)["datos"]["codigo"] == "MENSAJE_INVALIDO"
        enviar(ws, "venta.registrar")
        assert recibir(ws)["datos"]["codigo"] == "EVENTO_DESCONOCIDO"
        ws.send_text("x" * (16 * 1024 + 1))
        with pytest.raises(WebSocketDisconnect) as grande:
            recibir(ws)
        assert grande.value.code == 1009


def _preparar_par(cliente: TestClient) -> tuple[dict[str, Any], dict[str, Any]]:
    """PC con autoridad (entra primero) y móvil vinculado."""
    pc = iniciar_sesion(cliente)
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    vincular(cliente, pc, movil)
    return pc, movil


def test_flujo_escaner_dedup_y_ack_perdido_sin_tocar_inventario(
    cliente_real: TestClient,
) -> None:
    pc, movil = _preparar_par(cliente_real)
    categoria = crear_categoria(cliente_real, pc)
    producto = crear_producto(cliente_real, pc, categoria_id=categoria["id"], stock=4)
    carrito = str(uuid.uuid4())

    with conectar(cliente_real, pc) as ws_pc, conectar(cliente_real, movil) as ws_movil:
        # El móvil no puede abrir la sesión de escaneo.
        enviar(ws_movil, "scanner.start", {"operacion_cliente_id": carrito, "contexto": "VENTA"})
        assert esperar(ws_movil, "error")["datos"]["codigo"] == "SOLO_PC"

        enviar(ws_pc, "scanner.start", {"operacion_cliente_id": carrito, "contexto": "VENTA"})
        iniciada = esperar(ws_pc, "scanner.started")
        sesion_id = iniciada["sesion_id"]
        assert iniciada["datos"]["estado"] == "SOLICITADA"
        assert iniciada["datos"]["vence_en"]
        solicitud = esperar(ws_movil, "scanner.start")
        assert solicitud["sesion_id"] == sesion_id
        assert solicitud["datos"]["contexto"] == "VENTA"

        # Lectura antes de confirmar el lector: rechazada.
        enviar(
            ws_movil,
            "scanner.barcode",
            {"codigo": "123", "formato": "CODE_128"},
            sesion_id=sesion_id,
        )
        assert esperar(ws_movil, "error")["datos"]["codigo"] == "SESION_NO_ACTIVA"

        enviar(ws_movil, "scanner.ready", {"camara_permitida": True}, sesion_id=sesion_id)
        assert esperar(ws_pc, "scanner.ready")["sesion_id"] == sesion_id

        lectura = str(uuid.uuid4())
        datos_lectura = {"codigo": "ABC-1\r\n", "formato": "CODE_128"}
        enviar(ws_movil, "scanner.barcode", datos_lectura, sesion_id=sesion_id, id_evento=lectura)
        reenviada = esperar(ws_pc, "scanner.barcode")
        assert reenviada["id_evento"] == lectura
        assert reenviada["datos"] == {"codigo": "ABC-1", "formato": "CODE_128"}

        # Reintento del mismo evento sin ACK: se reenvía con el mismo ID, sin duplicar.
        enviar(ws_movil, "scanner.barcode", datos_lectura, sesion_id=sesion_id, id_evento=lectura)
        assert esperar(ws_pc, "scanner.barcode")["id_evento"] == lectura

        # Mismo ID con otro contenido: conflicto.
        enviar(
            ws_movil,
            "scanner.barcode",
            {"codigo": "OTRO", "formato": "CODE_128"},
            sesion_id=sesion_id,
            id_evento=lectura,
        )
        assert esperar(ws_movil, "error")["datos"]["codigo"] == "EVENTO_CONFLICTO"

        enviar(
            ws_pc,
            "scanner.ack",
            {
                "id_evento_escaneo": lectura,
                "resultado": "ACEPTADO",
                "producto_id": producto["id"],
            },
            sesion_id=sesion_id,
        )
        ack = esperar(ws_movil, "scanner.ack")
        assert ack["datos"]["resultado"] == "ACEPTADO"
        assert ack["datos"]["producto_id"] == producto["id"]

        # ACK perdido: el móvil reintenta y recibe el ACK guardado, no otra lectura.
        enviar(ws_movil, "scanner.barcode", datos_lectura, sesion_id=sesion_id, id_evento=lectura)
        assert esperar(ws_movil, "scanner.ack")["datos"]["resultado"] == "ACEPTADO"

        # Un segundo ACK distinto no cambia el resultado terminal.
        enviar(
            ws_pc,
            "scanner.ack",
            {"id_evento_escaneo": lectura, "resultado": "ERROR"},
            sesion_id=sesion_id,
        )
        assert esperar(ws_movil, "scanner.ack")["datos"]["resultado"] == "ACEPTADO"

        enviar(ws_pc, "scanner.stop", {"motivo": "VENTA_CONFIRMADA"}, sesion_id=sesion_id)
        assert esperar(ws_pc, "scanner.stopped")["datos"]["motivo"] == "VENTA_CONFIRMADA"
        assert esperar(ws_movil, "scanner.stopped")["sesion_id"] == sesion_id

        # Sesión cerrada: no admite más lecturas.
        enviar(
            ws_movil,
            "scanner.barcode",
            {"codigo": "X", "formato": "CODE_128"},
            sesion_id=sesion_id,
        )
        assert esperar(ws_movil, "error")["datos"]["codigo"] == "SESION_CERRADA"

    assert escalar("SELECT count(*) FROM motostock.eventos_escaner") == 1
    assert escalar("SELECT estado FROM motostock.eventos_escaner") == "ACEPTADO"
    assert escalar("SELECT count(*) FROM motostock.ventas") == 0
    assert (
        escalar(
            "SELECT stock_actual FROM motostock.productos WHERE id = :id",
            id=producto["id"],
        )
        == 4
    )


def test_contexto_que_muta_exige_autoridad_de_la_pc(cliente_real: TestClient) -> None:
    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")  # toma la autoridad
    pc = iniciar_sesion(cliente_real)
    vincular(cliente_real, pc, movil)

    with conectar(cliente_real, pc) as ws_pc:
        enviar(
            ws_pc,
            "scanner.start",
            {"operacion_cliente_id": str(uuid.uuid4()), "contexto": "VENTA"},
        )
        assert esperar(ws_pc, "error")["datos"]["codigo"] == "SIN_AUTORIDAD"
        # Consultar precio no modifica datos: se permite sin autoridad.
        enviar(
            ws_pc,
            "scanner.start",
            {"operacion_cliente_id": str(uuid.uuid4()), "contexto": "CONSULTA"},
        )
        assert esperar(ws_pc, "scanner.started")["datos"]["contexto"] == "CONSULTA"
        # El móvil no está conectado: la PC lo sabe en vez de esperar en silencio.
        assert esperar(ws_pc, "error")["datos"]["codigo"] == "DESTINO_NO_CONECTADO"


def test_desconexion_pausa_y_reanudacion_solo_con_el_mismo_carrito(
    cliente_real: TestClient,
) -> None:
    pc, movil = _preparar_par(cliente_real)
    carrito = str(uuid.uuid4())

    with conectar(cliente_real, pc) as ws_pc:
        with conectar(cliente_real, movil) as ws_movil:
            enviar(ws_pc, "scanner.start", {"operacion_cliente_id": carrito, "contexto": "VENTA"})
            sesion_id = esperar(ws_pc, "scanner.started")["sesion_id"]
            esperar(ws_movil, "scanner.start")
            enviar(ws_movil, "scanner.ready", {}, sesion_id=sesion_id)
            esperar(ws_pc, "scanner.ready")
        esperar(ws_pc, "device.disconnected")
        assert (
            escalar("SELECT estado FROM motostock.sesiones_escaner WHERE id = :id", id=sesion_id)
            == "PAUSADA"
        )

        with conectar(cliente_real, movil) as ws_movil:
            # El móvil no puede reactivar la sesión por su cuenta.
            enviar(ws_movil, "scanner.ready", {}, sesion_id=sesion_id)
            assert esperar(ws_movil, "error")["datos"]["codigo"] == "REANUDACION_PENDIENTE"
            # Otro carrito no reutiliza la sesión vieja.
            enviar(
                ws_pc,
                "scanner.start",
                {"operacion_cliente_id": str(uuid.uuid4()), "contexto": "VENTA"},
                sesion_id=sesion_id,
            )
            assert esperar(ws_pc, "error")["datos"]["codigo"] == "CONTEXTO_DISTINTO"
            # La PC confirma el mismo carrito y el móvil vuelve a quedar listo.
            enviar(
                ws_pc,
                "scanner.start",
                {"operacion_cliente_id": carrito, "contexto": "VENTA"},
                sesion_id=sesion_id,
            )
            assert esperar(ws_pc, "scanner.started")["sesion_id"] == sesion_id
            esperar(ws_movil, "scanner.start")
            enviar(ws_movil, "scanner.ready", {}, sesion_id=sesion_id)
            esperar(ws_pc, "scanner.ready")

    assert escalar("SELECT count(*) FROM motostock.sesiones_escaner") == 1


def test_nueva_sesion_cierra_la_anterior(cliente_real: TestClient) -> None:
    pc, movil = _preparar_par(cliente_real)
    with conectar(cliente_real, pc) as ws_pc, conectar(cliente_real, movil) as ws_movil:
        enviar(
            ws_pc,
            "scanner.start",
            {"operacion_cliente_id": str(uuid.uuid4()), "contexto": "VENTA"},
        )
        primera = esperar(ws_pc, "scanner.started")["sesion_id"]
        enviar(
            ws_pc,
            "scanner.start",
            {"operacion_cliente_id": str(uuid.uuid4()), "contexto": "ENTRADA"},
        )
        detenida = esperar(ws_movil, "scanner.stopped")
        assert detenida["sesion_id"] == primera
        assert detenida["datos"]["motivo"] == "REEMPLAZADA"
    assert escalar("SELECT count(*) FROM motostock.sesiones_escaner WHERE estado <> 'CERRADA'") == 1


def test_notificaciones_despues_del_commit(cliente_real: TestClient) -> None:
    pc, movil = _preparar_par(cliente_real)
    categoria = crear_categoria(cliente_real, pc)

    with conectar(cliente_real, movil) as ws_movil:
        producto = crear_producto(cliente_real, pc, categoria_id=categoria["id"], stock=1)
        cambiado = esperar(ws_movil, "products.updated")
        assert producto["id"] in cambiado["datos"]["producto_ids"]
        assert esperar(ws_movil, "sync.required")["datos"]["cursor"] >= 1

        # Una venta rechazada (stock insuficiente) hace rollback y no se anuncia.
        rechazada = cliente_real.post(
            f"{API}/ventas",
            json={
                "id": str(uuid.uuid4()),
                "productos": [
                    {
                        "producto_id": producto["id"],
                        "cantidad": 5,
                        "precio_unitario_centimos": producto["precio_venta_centimos"],
                        "version_producto": producto["version"],
                    }
                ],
                "descuento_centimos": 0,
                "pagos": [
                    {"metodo": "EFECTIVO", "importe_centimos": 5000, "recibido_centimos": 5000}
                ],
            },
            headers=cabeceras(pc),
        )
        assert rechazada.status_code == 409, rechazada.text
        total = producto["precio_venta_centimos"]
        venta = cliente_real.post(
            f"{API}/ventas",
            json={
                "id": str(uuid.uuid4()),
                "productos": [
                    {
                        "producto_id": producto["id"],
                        "cantidad": 1,
                        "precio_unitario_centimos": total,
                        "version_producto": producto["version"],
                    }
                ],
                "descuento_centimos": 0,
                "pagos": [
                    {"metodo": "EFECTIVO", "importe_centimos": total, "recibido_centimos": total}
                ],
            },
            headers=cabeceras(pc),
        )
        assert venta.status_code == 201, venta.text
        anunciada = esperar(ws_movil, "sales.created")
        assert anunciada["datos"]["venta_id"] == venta.json()["id"]

        # Transferencia solicitada: el móvil destino se entera sin consultar.
        cliente_real.post(
            f"{API}/control/request",
            json={
                "transferencia_id": str(uuid.uuid4()),
                "destino_id": movil["dispositivo"]["id"],
                "version_esperada": pc["control_version"],
                "generacion_servidor": pc["generacion"],
            },
            headers=auth(pc),
        ).raise_for_status()
        solicitud = esperar(ws_movil, "control.transfer_requested")
        assert solicitud["datos"]["destino_id"] == movil["dispositivo"]["id"]
        assert esperar(ws_movil, "control.changed")["datos"]["estado"] == "TRANSFERRING"


def test_logout_revoca_la_conexion(cliente_real: TestClient) -> None:
    pc, movil = _preparar_par(cliente_real)
    with conectar(cliente_real, movil) as ws_movil:
        assert cliente_real.post(f"{API}/auth/logout", headers=auth(movil)).status_code == 204
        assert esperar(ws_movil, "session.revoked")["datos"]["motivo"] == "SESION_NO_VIGENTE"
        with pytest.raises(WebSocketDisconnect) as cierre:
            recibir(ws_movil)
        assert cierre.value.code == 4001
    # Tras el logout no se puede volver a conectar con el mismo token.
    assert codigo_de_rechazo(cliente_real, auth(movil)) == 4401
