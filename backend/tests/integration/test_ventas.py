"""Pruebas de ventas: dinero, pagos, idempotencia y devoluciones."""

from __future__ import annotations

import uuid
from typing import Any

import pytest
from fastapi.testclient import TestClient

from tests.integration.apoyo import (
    cabeceras,
    crear_categoria,
    crear_producto,
)

API = "/api/v1"
pytestmark = pytest.mark.integration


def _producto(cliente: TestClient, sesion: dict[str, Any]) -> dict:
    categoria = crear_categoria(cliente, sesion)
    return crear_producto(cliente, sesion, categoria_id=categoria["id"], precio=1000, stock=10)


def _cuerpo_venta(
    producto: dict,
    *,
    venta_id: uuid.UUID | None = None,
    cantidad: int = 3,
    descuento: int = 100,
    pagos: list[dict] | None = None,
) -> dict:
    return {
        "id": str(venta_id or uuid.uuid4()),
        "productos": [
            {
                "producto_id": producto["id"],
                "cantidad": cantidad,
                "precio_unitario_centimos": producto["precio_venta_centimos"],
                "version_producto": producto["version"],
            }
        ],
        "descuento_centimos": descuento,
        "pagos": pagos
        if pagos is not None
        else [
            {"metodo": "YAPE", "importe_centimos": 1400},
            {
                "metodo": "EFECTIVO",
                "importe_centimos": 1500,
                "recibido_centimos": 2000,
            },
        ],
    }


def test_venta_con_descuento_y_pago_mixto(cliente: TestClient, desktop: dict[str, Any]) -> None:
    producto = _producto(cliente, desktop)
    respuesta = cliente.post(
        f"{API}/ventas", json=_cuerpo_venta(producto), headers=cabeceras(desktop)
    )
    assert respuesta.status_code == 201, respuesta.text
    venta = respuesta.json()
    assert venta["subtotal_centimos"] == 3000
    assert venta["descuento_centimos"] == 100
    assert venta["total_centimos"] == 2900
    detalle = venta["detalles"][0]
    assert detalle["descuento_asignado_centimos"] == 100
    assert detalle["total_centimos"] == 2900
    pagos = {pago["metodo"]: pago for pago in venta["pagos"]}
    assert pagos["EFECTIVO"]["vuelto_centimos"] == 500
    assert pagos["YAPE"]["vuelto_centimos"] is None
    assert venta["codigo_venta"].startswith("V-")

    actual = cliente.get(f"{API}/productos/{producto['id']}", headers=cabeceras(desktop)).json()
    assert actual["stock_actual"] == 7


def test_idempotencia_de_venta(cliente: TestClient, desktop: dict[str, Any]) -> None:
    producto = _producto(cliente, desktop)
    venta_id = uuid.uuid4()
    clave = uuid.uuid4()
    cuerpo = _cuerpo_venta(producto, venta_id=venta_id)

    primera = cliente.post(f"{API}/ventas", json=cuerpo, headers=cabeceras(desktop, clave=clave))
    segunda = cliente.post(f"{API}/ventas", json=cuerpo, headers=cabeceras(desktop, clave=clave))
    assert primera.status_code == 201
    assert segunda.status_code == 201
    assert primera.json() == segunda.json()

    actual = cliente.get(f"{API}/productos/{producto['id']}", headers=cabeceras(desktop)).json()
    assert actual["stock_actual"] == 7

    conflicto = cliente.post(
        f"{API}/ventas",
        json={**cuerpo, "descuento_centimos": 0},
        headers=cabeceras(desktop, clave=clave),
    )
    assert conflicto.status_code == 409
    assert conflicto.json()["error"]["codigo"] == "IDEMPOTENCIA_CONFLICTO"


def test_pagos_no_cuadran(cliente: TestClient, desktop: dict[str, Any]) -> None:
    producto = _producto(cliente, desktop)
    cuerpo = _cuerpo_venta(
        producto,
        pagos=[{"metodo": "YAPE", "importe_centimos": 1000}],
    )
    respuesta = cliente.post(f"{API}/ventas", json=cuerpo, headers=cabeceras(desktop))
    assert respuesta.status_code == 409
    assert respuesta.json()["error"]["codigo"] == "PAGOS_NO_CUADRAN"


def test_total_cero_requiere_confirmacion(cliente: TestClient, desktop: dict[str, Any]) -> None:
    producto = _producto(cliente, desktop)
    cuerpo = _cuerpo_venta(producto, descuento=3000, pagos=[])
    sin_confirmar = cliente.post(f"{API}/ventas", json=cuerpo, headers=cabeceras(desktop))
    assert sin_confirmar.status_code == 409
    assert sin_confirmar.json()["error"]["codigo"] == "CONFIRMAR_TOTAL_CERO"

    confirmada = cliente.post(
        f"{API}/ventas",
        json={**cuerpo, "confirmar_total_cero": True},
        headers=cabeceras(desktop),
    )
    assert confirmada.status_code == 201, confirmada.text
    assert confirmada.json()["total_centimos"] == 0
    assert confirmada.json()["pagos"] == []


def test_devolucion_parcial_y_anulacion(cliente: TestClient, desktop: dict[str, Any]) -> None:
    producto = _producto(cliente, desktop)
    venta = cliente.post(
        f"{API}/ventas", json=_cuerpo_venta(producto), headers=cabeceras(desktop)
    ).json()
    detalle = venta["detalles"][0]

    devolucion = cliente.post(
        f"{API}/ventas/{venta['id']}/devoluciones",
        json={
            "id": str(uuid.uuid4()),
            "motivo": "Cliente devuelve una unidad",
            "detalles": [
                {
                    "detalle_venta_id": detalle["id"],
                    "cantidad": 1,
                    "reingresa_stock": True,
                }
            ],
            "reembolsos": [{"metodo": "EFECTIVO", "importe_centimos": 967}],
        },
        headers=cabeceras(desktop),
    )
    assert devolucion.status_code == 201, devolucion.text
    devuelto = devolucion.json()
    assert devuelto["importe_total_centimos"] == 967
    assert devuelto["estado_venta"] == "DEVUELTA_PARCIAL"

    actual = cliente.get(f"{API}/productos/{producto['id']}", headers=cabeceras(desktop)).json()
    assert actual["stock_actual"] == 8

    excedida = cliente.post(
        f"{API}/ventas/{venta['id']}/devoluciones",
        json={
            "id": str(uuid.uuid4()),
            "motivo": "Devolución excedida",
            "detalles": [
                {
                    "detalle_venta_id": detalle["id"],
                    "cantidad": 3,
                    "reingresa_stock": True,
                }
            ],
            "reembolsos": [{"metodo": "EFECTIVO", "importe_centimos": 2900}],
        },
        headers=cabeceras(desktop),
    )
    assert excedida.status_code == 409
    assert excedida.json()["error"]["codigo"] == "CANTIDAD_EXCEDIDA"

    anulacion = cliente.post(
        f"{API}/ventas/{venta['id']}/anular",
        json={
            "id_anulacion": str(uuid.uuid4()),
            "motivo": "Anulación del saldo",
            "detalles": [
                {
                    "detalle_venta_id": detalle["id"],
                    "cantidad": 2,
                    "reingresa_stock": True,
                }
            ],
            "reembolsos": [{"metodo": "EFECTIVO", "importe_centimos": 1933}],
        },
        headers=cabeceras(desktop),
    )
    assert anulacion.status_code == 200, anulacion.text
    # Con una devolución parcial previa, el saldo se completa como devolución.
    assert anulacion.json()["tipo"] == "TOTAL"
    assert anulacion.json()["estado_venta"] == "DEVUELTA_TOTAL"
    assert anulacion.json()["importe_total_centimos"] == 1933

    final = cliente.get(f"{API}/productos/{producto['id']}", headers=cabeceras(desktop)).json()
    assert final["stock_actual"] == 10


def test_reembolso_incorrecto(cliente: TestClient, desktop: dict[str, Any]) -> None:
    producto = _producto(cliente, desktop)
    venta = cliente.post(
        f"{API}/ventas", json=_cuerpo_venta(producto), headers=cabeceras(desktop)
    ).json()
    detalle = venta["detalles"][0]
    respuesta = cliente.post(
        f"{API}/ventas/{venta['id']}/devoluciones",
        json={
            "id": str(uuid.uuid4()),
            "motivo": "Importe equivocado",
            "detalles": [
                {
                    "detalle_venta_id": detalle["id"],
                    "cantidad": 1,
                    "reingresa_stock": True,
                }
            ],
            "reembolsos": [{"metodo": "EFECTIVO", "importe_centimos": 1}],
        },
        headers=cabeceras(desktop),
    )
    assert respuesta.status_code == 409
    assert respuesta.json()["error"]["codigo"] == "REEMBOLSO_NO_COINCIDE"
