"""Pruebas de documentos PDF y reportes."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Any
from zoneinfo import ZoneInfo

import pytest
from fastapi.testclient import TestClient

from tests.integration.apoyo import (
    auth,
    cabeceras,
    crear_categoria,
    crear_producto,
    operacion_push,
    registrar_venta,
)

API = "/api/v1"
pytestmark = pytest.mark.integration

# 23:30 en Lima es ya el día siguiente en UTC: el reporte agrupa por día local.
FECHA_LIMA = "2026-01-15T23:30:00-05:00"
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
    venta = registrar_venta(cliente, desktop, producto=producto, cantidad=2)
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


def _reporte(cliente: TestClient, sesion: dict[str, Any], dia: str) -> dict[str, Any]:
    reporte = cliente.get(
        f"{API}/reportes/ventas-diarias", params={"fecha": dia}, headers=auth(sesion)
    )
    assert reporte.status_code == 200, reporte.text
    return dict(reporte.json())


def test_reporte_ventas_diarias_y_reembolso_de_otro_dia(
    cliente: TestClient, movil: dict[str, Any]
) -> None:
    """AC-17: la venta cuenta en su día local; el reembolso, en el día en que ocurre."""
    producto = _producto(cliente, movil)
    # Venta offline registrada en el móvil con su fecha (solo el push la admite).
    contenido = {
        "id": str(uuid.uuid4()),
        "productos": [
            {
                "producto_id": producto["id"],
                "cantidad": 2,
                "precio_unitario_centimos": 1000,
                "version_producto": producto["version"],
            }
        ],
        "descuento_centimos": 0,
        "pagos": [{"metodo": "EFECTIVO", "importe_centimos": 2000, "recibido_centimos": 2000}],
        "fecha": FECHA_LIMA,
    }
    push = cliente.post(
        f"{API}/sync/push",
        json={
            "operaciones": [
                operacion_push(movil, tipo="REGISTRAR_VENTA", secuencia=1, contenido=contenido)
            ]
        },
        headers=auth(movil),
    )
    venta = push.json()["resultados"][0]["resultado"]
    assert venta is not None, push.text
    devolucion = cliente.post(
        f"{API}/ventas/{venta['id']}/devoluciones",
        json={
            "id": str(uuid.uuid4()),
            "motivo": "Devolución de una unidad",
            "detalles": [
                {
                    "detalle_venta_id": venta["detalles"][0]["id"],
                    "cantidad": 1,
                    "reingresa_stock": True,
                }
            ],
            "reembolsos": [{"metodo": "EFECTIVO", "importe_centimos": 1000}],
        },
        headers=cabeceras(movil),
    )
    assert devolucion.status_code == 201, devolucion.text

    dia_venta = _reporte(cliente, movil, DIA)
    assert dia_venta["ventas_confirmadas"] == 1
    assert dia_venta["ventas_anuladas"] == 0
    assert dia_venta["unidades_vendidas"] == 2
    assert dia_venta["importe_bruto_centimos"] == 2000
    assert dia_venta["cobrado_centimos"] == 2000
    assert dia_venta["reembolsado_centimos"] == 0
    assert dia_venta["neto_centimos"] == 2000
    assert _reporte(cliente, movil, "2026-01-16")["ventas_confirmadas"] == 0

    hoy = datetime.now(ZoneInfo("America/Lima")).date().isoformat()
    dia_reembolso = _reporte(cliente, movil, hoy)
    assert dia_reembolso["ventas_confirmadas"] == 0
    assert dia_reembolso["reembolsado_centimos"] == 1000
    assert dia_reembolso["neto_centimos"] == -1000
    efectivo = {m["metodo"]: m for m in dia_reembolso["metodos"]}["EFECTIVO"]
    assert efectivo == {
        "metodo": "EFECTIVO",
        "cobrado_centimos": 0,
        "reembolsado_centimos": 1000,
        "neto_centimos": -1000,
    }


def test_reporte_cuenta_ventas_anuladas(cliente: TestClient, desktop: dict[str, Any]) -> None:
    """H-29: la anulada entra en el bruto y su reembolso resta el mismo día."""
    producto = _producto(cliente, desktop)
    venta = registrar_venta(cliente, desktop, producto=producto, cantidad=1).json()
    anulada = cliente.post(
        f"{API}/ventas/{venta['id']}/anular",
        json={
            "id_anulacion": str(uuid.uuid4()),
            "motivo": "Error de registro",
            "detalles": [
                {
                    "detalle_venta_id": venta["detalles"][0]["id"],
                    "cantidad": 1,
                    "reingresa_stock": True,
                }
            ],
            "reembolsos": [{"metodo": "EFECTIVO", "importe_centimos": 1000}],
        },
        headers=cabeceras(desktop),
    )
    assert anulada.status_code in (200, 201), anulada.text
    hoy = datetime.now(ZoneInfo("America/Lima")).date().isoformat()
    cuerpo = _reporte(cliente, desktop, hoy)
    assert cuerpo["ventas_confirmadas"] == 1
    assert cuerpo["ventas_anuladas"] == 1
    assert cuerpo["neto_centimos"] == 0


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


PELIGROSOS = [
    '=HYPERLINK("http://ejemplo.invalido","clic")',
    "+1+1",
    "-2+3",
    "@SUMA(A1)",
    "\t=1+1",
]


def test_excel_no_escribe_formulas_desde_texto(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    """Regresión H-09: un nombre que empezaba por '=' se exportaba como fórmula."""
    from decimal import Decimal
    from io import BytesIO

    from openpyxl import load_workbook

    categoria = crear_categoria(cliente, desktop, "=CMD()")
    for indice, nombre in enumerate(PELIGROSOS):
        crear_producto(
            cliente,
            desktop,
            categoria_id=categoria["id"],
            nombre=nombre,
            precio=1050 + indice,
            stock=indice,
        )
    respuesta = cliente.get(f"{API}/reportes/inventario.xlsx", headers=cabeceras(desktop))
    assert respuesta.status_code == 200, respuesta.text

    hoja = load_workbook(BytesIO(respuesta.content)).active
    filas = list(hoja.iter_rows(min_row=2))
    assert len(filas) == len(PELIGROSOS)
    for fila in filas:
        for celda in fila:
            assert celda.data_type != "f", (celda.coordinate, celda.value)
    nombres = {fila[1].value for fila in filas}
    # El catálogo recorta espacios: "\t=1+1" se guarda como "=1+1", igual de peligroso.
    assert nombres == {nombre.strip() for nombre in PELIGROSOS}
    assert {fila[4].value for fila in filas} == {"=CMD()"}
    precios = sorted(Decimal(str(fila[5].value)) for fila in filas)
    assert precios[0] == Decimal("10.50")
    assert all(fila[5].data_type == "n" for fila in filas)
