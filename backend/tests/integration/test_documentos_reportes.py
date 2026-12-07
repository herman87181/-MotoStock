"""Pruebas de documentos PDF y reportes."""

from __future__ import annotations

from typing import Any

import pytest
from fastapi.testclient import TestClient

from tests.integration.apoyo import (
    cabeceras,
    crear_categoria,
    crear_producto,
    registrar_venta,
)

API = "/api/v1"
pytestmark = pytest.mark.integration

FECHA_LIMA = "2026-01-15T15:00:00-05:00"
DIA = "2026-01-15"


def _producto(cliente: TestClient, sesion: dict[str, Any]) -> dict:
    categoria = crear_categoria(cliente, sesion)
    return crear_producto(cliente, sesion, categoria_id=categoria["id"], precio=1000, stock=10)


def test_etiquetas_pdf(cliente: TestClient, desktop: dict[str, Any]) -> None:
    producto = _producto(cliente, desktop)
    codigo = producto["codigos"][0]
    respuesta = cliente.post(
        f"{API}/documentos/etiquetas",
        json={
            "items": [
                {
                    "producto_id": producto["id"],
                    "codigo_id": codigo["id"],
                    "cantidad": 2,
                }
            ]
        },
        headers=cabeceras(desktop),
    )
    assert respuesta.status_code == 200, respuesta.text
    assert respuesta.headers["content-type"] == "application/pdf"
    assert respuesta.content.startswith(b"%PDF")

    ajeno = cliente.post(
        f"{API}/documentos/etiquetas",
        json={
            "items": [
                {
                    "producto_id": producto["id"],
                    "codigo_id": "00000000-0000-0000-0000-000000000000",
                    "cantidad": 1,
                }
            ]
        },
        headers=cabeceras(desktop),
    )
    assert ajeno.status_code == 404
    assert ajeno.json()["error"]["codigo"] == "CODIGO_NO_EXISTE"


def test_comprobante_interno_pdf(cliente: TestClient, desktop: dict[str, Any]) -> None:
    producto = _producto(cliente, desktop)
    venta = registrar_venta(cliente, desktop, producto=producto, cantidad=2, fecha=FECHA_LIMA)
    assert venta.status_code == 201, venta.text
    respuesta = cliente.get(
        f"{API}/ventas/{venta.json()['id']}/comprobante", headers=cabeceras(desktop)
    )
    assert respuesta.status_code == 200, respuesta.text
    assert respuesta.headers["content-type"] == "application/pdf"
    assert respuesta.content.startswith(b"%PDF")

    inexistente = cliente.get(
        f"{API}/ventas/00000000-0000-0000-0000-000000000000/comprobante",
        headers=cabeceras(desktop),
    )
    assert inexistente.status_code == 404


def test_reporte_ventas_diarias_y_reembolsos(cliente: TestClient, desktop: dict[str, Any]) -> None:
    producto = _producto(cliente, desktop)
    venta = registrar_venta(
        cliente, desktop, producto=producto, cantidad=2, fecha=FECHA_LIMA
    ).json()
    detalle = venta["detalles"][0]

    devolucion = cliente.post(
        f"{API}/ventas/{venta['id']}/devoluciones",
        json={
            "id": "c95b1e1e-1111-4222-8333-444455556666",
            "motivo": "Devolución de una unidad",
            "detalles": [
                {
                    "detalle_venta_id": detalle["id"],
                    "cantidad": 1,
                    "reingresa_stock": True,
                }
            ],
            "reembolsos": [{"metodo": "EFECTIVO", "importe_centimos": 1000}],
            "fecha": FECHA_LIMA,
        },
        headers=cabeceras(desktop),
    )
    assert devolucion.status_code == 201, devolucion.text

    reporte = cliente.get(
        f"{API}/reportes/ventas-diarias",
        params={"fecha": DIA},
        headers=cabeceras(desktop),
    )
    assert reporte.status_code == 200, reporte.text
    cuerpo = reporte.json()
    assert cuerpo["fecha"] == DIA
    assert cuerpo["ventas_confirmadas"] == 1
    assert cuerpo["unidades_vendidas"] == 2
    assert cuerpo["importe_bruto_centimos"] == 2000
    assert cuerpo["descuentos_centimos"] == 0
    assert cuerpo["cobrado_centimos"] == 2000
    assert cuerpo["reembolsado_centimos"] == 1000
    assert cuerpo["neto_centimos"] == 1000
    efectivo = {m["metodo"]: m for m in cuerpo["metodos"]}["EFECTIVO"]
    assert efectivo == {
        "metodo": "EFECTIVO",
        "cobrado_centimos": 2000,
        "reembolsado_centimos": 1000,
        "neto_centimos": 1000,
    }


def test_reporte_dia_sin_ventas(cliente: TestClient, desktop: dict[str, Any]) -> None:
    respuesta = cliente.get(
        f"{API}/reportes/ventas-diarias",
        params={"fecha": "2025-01-01"},
        headers=cabeceras(desktop),
    )
    assert respuesta.status_code == 200
    cuerpo = respuesta.json()
    assert cuerpo["ventas_confirmadas"] == 0
    assert cuerpo["neto_centimos"] == 0
    assert cuerpo["metodos"] == []


def test_fecha_invalida_en_reporte(cliente: TestClient, desktop: dict[str, Any]) -> None:
    respuesta = cliente.get(
        f"{API}/reportes/ventas-diarias",
        params={"fecha": "2026-13-40"},
        headers=cabeceras(desktop),
    )
    assert respuesta.status_code == 422


def test_exportacion_inventario_xlsx(cliente: TestClient, desktop: dict[str, Any]) -> None:
    _producto(cliente, desktop)
    respuesta = cliente.get(f"{API}/reportes/inventario.xlsx", headers=cabeceras(desktop))
    assert respuesta.status_code == 200, respuesta.text
    assert (
        respuesta.headers["content-type"]
        == "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    )
    assert respuesta.content.startswith(b"PK")
