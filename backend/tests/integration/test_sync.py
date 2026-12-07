"""Pruebas de sincronización offline: push, pull, recibos y conflictos."""

from __future__ import annotations

import uuid
from datetime import UTC, datetime
from typing import Any

import pytest
from fastapi.testclient import TestClient

from tests.integration.apoyo import (
    cabeceras,
    crear_categoria,
    crear_producto,
    iniciar_sesion,
)

API = "/api/v1"
pytestmark = pytest.mark.integration


def _ahora() -> str:
    return datetime.now(UTC).isoformat()


def _venta(producto: dict, cantidad: int = 2) -> dict:
    total = producto["precio_venta_centimos"] * cantidad
    return {
        "id": str(uuid.uuid4()),
        "productos": [
            {
                "producto_id": producto["id"],
                "cantidad": cantidad,
                "precio_unitario_centimos": producto["precio_venta_centimos"],
                "version_producto": producto["version"],
            }
        ],
        "descuento_centimos": 0,
        "pagos": [
            {
                "metodo": "EFECTIVO",
                "importe_centimos": total,
                "recibido_centimos": total,
            }
        ],
    }


def _push(
    cliente: TestClient,
    sesion: dict[str, Any],
    *,
    operacion_id: uuid.UUID,
    tipo: str,
    secuencia: int,
    contenido: dict,
) -> dict:
    respuesta = cliente.post(
        f"{API}/sync/push",
        json={
            "operaciones": [
                {
                    "id": str(operacion_id),
                    "tipo": tipo,
                    "secuencia_local": secuencia,
                    "version_control": sesion["control_version"],
                    "fecha_dispositivo": _ahora(),
                    "contenido": contenido,
                }
            ]
        },
        headers={"Authorization": f"Bearer {sesion['access_token']}"},
    )
    assert respuesta.status_code == 200, respuesta.text
    return respuesta.json()


def test_push_pull_y_recibo_idempotente(cliente: TestClient, propietario: object) -> None:
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    categoria = crear_categoria(cliente, movil, "Offline")
    producto = crear_producto(cliente, movil, categoria_id=categoria["id"], precio=1500, stock=10)
    venta = _venta(producto)
    operacion_id = uuid.UUID(venta["id"])

    resultado = _push(
        cliente,
        movil,
        operacion_id=operacion_id,
        tipo="REGISTRAR_VENTA",
        secuencia=1,
        contenido=venta,
    )
    assert resultado["resultados"][0]["estado"] == "PROCESADA"
    assert resultado["resultados"][0]["resultado"]["total_centimos"] == 3000
    assert resultado["cursor_actual"] > 0

    recibo = cliente.get(
        f"{API}/sync/operations/{operacion_id}",
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    )
    assert recibo.status_code == 200, recibo.text
    assert recibo.json()["estado"] == "PROCESADA"
    assert recibo.json()["secuencia_local"] == 1

    repetido = _push(
        cliente,
        movil,
        operacion_id=operacion_id,
        tipo="REGISTRAR_VENTA",
        secuencia=1,
        contenido=venta,
    )
    assert repetido["resultados"][0]["estado"] == "PROCESADA"
    assert repetido["resultados"][0]["resultado"] == resultado["resultados"][0]["resultado"]

    pull = cliente.get(
        f"{API}/sync/pull",
        params={"cursor": 0},
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    )
    assert pull.status_code == 200, pull.text
    cuerpo = pull.json()
    assert cuerpo["grupos"]
    assert cuerpo["siguiente_cursor"] > 0
    entidades = {cambio["entidad"] for grupo in cuerpo["grupos"] for cambio in grupo["cambios"]}
    assert "venta" in entidades

    stock = cliente.get(f"{API}/productos/{producto['id']}", headers=cabeceras(movil)).json()
    assert stock["stock_actual"] == 8


def test_secuencia_y_tipo_invalido(cliente: TestClient, propietario: object) -> None:
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    categoria = crear_categoria(cliente, movil)
    producto = crear_producto(cliente, movil, categoria_id=categoria["id"])

    hueco = _push(
        cliente,
        movil,
        operacion_id=uuid.uuid4(),
        tipo="REGISTRAR_VENTA",
        secuencia=3,
        contenido=_venta(producto),
    )
    assert hueco["resultados"][0]["estado"] == "NO_PROCESADA"
    assert hueco["resultados"][0]["error"]["codigo"] == "SECUENCIA_NO_ESPERADA"

    invalido = _push(
        cliente,
        movil,
        operacion_id=uuid.uuid4(),
        tipo="REGISTRAR_DEVOLUCION",
        secuencia=1,
        contenido={"id": str(uuid.uuid4())},
    )
    assert invalido["resultados"][0]["estado"] == "RECHAZADA"


def test_conflicto_y_resolucion_por_recibo(cliente: TestClient, propietario: object) -> None:
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    categoria = crear_categoria(cliente, movil)
    producto = crear_producto(cliente, movil, categoria_id=categoria["id"], precio=1000, stock=2)
    venta_valida = _venta(producto, cantidad=1)

    primera = _push(
        cliente,
        movil,
        operacion_id=uuid.UUID(venta_valida["id"]),
        tipo="REGISTRAR_VENTA",
        secuencia=1,
        contenido=venta_valida,
    )
    assert primera["resultados"][0]["estado"] == "PROCESADA"

    venta_sin_stock = _venta(producto, cantidad=5)
    conflicto_id = uuid.UUID(venta_sin_stock["id"])
    conflictiva = _push(
        cliente,
        movil,
        operacion_id=conflicto_id,
        tipo="REGISTRAR_VENTA",
        secuencia=2,
        contenido=venta_sin_stock,
    )
    assert conflictiva["resultados"][0]["estado"] == "CONFLICTO"
    assert conflictiva["resultados"][0]["error"]["codigo"] == "STOCK_INSUFICIENTE"

    listado = cliente.get(
        f"{API}/sync/conflicts",
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    )
    assert listado.status_code == 200, listado.text
    pendientes = {item["id"] for item in listado.json()["items"]}
    assert str(conflicto_id) in pendientes

    resolucion = cliente.post(
        f"{API}/sync/conflicts/{conflicto_id}/resolve",
        json={
            "id_resolucion": str(uuid.uuid4()),
            "motivo": "Se reutiliza el recibo procesado equivalente",
            "accion": "VINCULAR_RECIBO",
            "datos": {"recibo_id": venta_valida["id"]},
        },
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    )
    assert resolucion.status_code == 200, resolucion.text
    assert resolucion.json()["estado"] == "PROCESADA"

    estado = cliente.get(
        f"{API}/sync/status",
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    )
    assert estado.status_code == 200
    assert estado.json()["cursor_central"] >= 1


def test_bootstrap_expone_configuracion(cliente: TestClient, propietario: object) -> None:
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    respuesta = cliente.get(
        f"{API}/sync/bootstrap",
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    )
    assert respuesta.status_code == 200, respuesta.text
    cuerpo = respuesta.json()
    assert cuerpo["configuracion"]["nombre_negocio"] == "MotoStock"
    assert cuerpo["configuracion"]["moneda"] == "PEN"
    assert isinstance(cuerpo["cursor"], int)
    assert "control" in cuerpo
    assert "productos" in cuerpo
