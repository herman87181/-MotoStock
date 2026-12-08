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
            "reembolsos": [{"metodo": "EFECTIVO", "importe_centimos": 966}],
        },
        headers=cabeceras(desktop),
    )
    assert devolucion.status_code == 201, devolucion.text
    devuelto = devolucion.json()
    # floor(2900 × 1 / 3) = 966 (docs/04: importe acumulado con piso).
    assert devuelto["importe_total_centimos"] == 966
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
            "reembolsos": [{"metodo": "EFECTIVO", "importe_centimos": 1934}],
        },
        headers=cabeceras(desktop),
    )
    assert anulacion.status_code == 200, anulacion.text
    # Con una devolución parcial previa, el saldo se completa como devolución.
    assert anulacion.json()["tipo"] == "TOTAL"
    assert anulacion.json()["estado_venta"] == "DEVUELTA_TOTAL"
    # 2900 − 966: la devolución final recupera exactamente el total de la línea.
    assert anulacion.json()["importe_total_centimos"] == 1934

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


def _vender(
    cliente: TestClient,
    sesion: dict[str, Any],
    *,
    precio: int,
    cantidad: int,
    descuento: int,
    stock: int = 50,
) -> tuple[dict, dict]:
    categoria = crear_categoria(cliente, sesion, f"Cat {uuid.uuid4().hex[:8]}")
    producto = crear_producto(
        cliente, sesion, categoria_id=categoria["id"], precio=precio, stock=stock
    )
    total = precio * cantidad - descuento
    venta = cliente.post(
        f"{API}/ventas",
        json=_cuerpo_venta(
            producto,
            cantidad=cantidad,
            descuento=descuento,
            pagos=[{"metodo": "YAPE", "importe_centimos": total}],
        ),
        headers=cabeceras(sesion),
    )
    assert venta.status_code == 201, venta.text
    return producto, venta.json()


def _devolver(
    cliente: TestClient,
    sesion: dict[str, Any],
    venta: dict,
    cantidad: int,
    importe: int,
) -> Any:
    return cliente.post(
        f"{API}/ventas/{venta['id']}/devoluciones",
        json={
            "id": str(uuid.uuid4()),
            "motivo": "Devolución parcial",
            "detalles": [
                {
                    "detalle_venta_id": venta["detalles"][0]["id"],
                    "cantidad": cantidad,
                    "reingresa_stock": True,
                }
            ],
            "reembolsos": [{"metodo": "YAPE", "importe_centimos": importe}],
        },
        headers=cabeceras(sesion),
    )


@pytest.mark.parametrize(
    ("precio", "cantidad", "descuento", "particion"),
    [
        (1000, 3, 1000, [1, 1, 1]),  # total 2000: el redondeo aislado daba 2001
        (1000, 3, 1000, [2, 1]),
        (1000, 3, 1000, [1, 2]),
        (143, 7, 0, [3, 1, 3]),  # total 1001
        (999, 6, 995, [1, 1, 1, 1, 1, 1]),
    ],
)
def test_devoluciones_parciales_acumuladas_cuadran_con_el_total(
    cliente: TestClient,
    desktop: dict[str, Any],
    precio: int,
    cantidad: int,
    descuento: int,
    particion: list[int],
) -> None:
    """Regresión H-01: ningún prefijo supera el total y la suma final es exacta."""
    _, venta = _vender(cliente, desktop, precio=precio, cantidad=cantidad, descuento=descuento)
    total_linea = venta["detalles"][0]["total_centimos"]
    acumuladas = 0
    reembolsado = 0
    for parte in particion:
        acumuladas += parte
        # Oráculo de docs/04: floor(total × acumuladas / cantidad) − ya devuelto.
        esperado = total_linea * acumuladas // cantidad - reembolsado
        respuesta = _devolver(cliente, desktop, venta, parte, esperado)
        assert respuesta.status_code == 201, respuesta.text
        assert respuesta.json()["importe_total_centimos"] == esperado
        reembolsado += esperado
        assert reembolsado <= total_linea
    assert reembolsado == total_linea
    assert respuesta.json()["estado_venta"] == "DEVUELTA_TOTAL"


def test_reembolso_superior_al_calculado_se_rechaza(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    _, venta = _vender(cliente, desktop, precio=1000, cantidad=3, descuento=1000)
    respuesta = _devolver(cliente, desktop, venta, 1, 667)
    assert respuesta.status_code == 409
    assert respuesta.json()["error"]["codigo"] == "REEMBOLSO_NO_COINCIDE"
    assert respuesta.json()["error"]["detalles"]["importe_calculado_centimos"] == 666


def _anular(
    cliente: TestClient,
    sesion: dict[str, Any],
    venta: dict,
    cantidad: int,
    importe: int,
) -> Any:
    return cliente.post(
        f"{API}/ventas/{venta['id']}/anular",
        json={
            "id_anulacion": str(uuid.uuid4()),
            "motivo": "Error de registro",
            "detalles": [
                {
                    "detalle_venta_id": venta["detalles"][0]["id"],
                    "cantidad": cantidad,
                    "reingresa_stock": True,
                }
            ],
            "reembolsos": [{"metodo": "YAPE", "importe_centimos": importe}],
        },
        headers=cabeceras(sesion),
    )


def test_anulacion_debe_cubrir_todas_las_unidades_pendientes(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    """Regresión H-02: anular 1 de 3 dejaba la venta ANULADA con 2 sin devolver."""
    producto, venta = _vender(cliente, desktop, precio=1000, cantidad=3, descuento=0, stock=5)

    parcial = _anular(cliente, desktop, venta, 1, 1000)
    assert parcial.status_code == 422, parcial.text
    assert parcial.json()["error"]["codigo"] == "ANULACION_INCOMPLETA"
    sin_cambios = cliente.get(f"{API}/ventas/{venta['id']}", headers=cabeceras(desktop)).json()
    assert sin_cambios["estado"] == "CONFIRMADA"
    stock = cliente.get(f"{API}/productos/{producto['id']}", headers=cabeceras(desktop)).json()
    assert stock["stock_actual"] == 2

    completa = _anular(cliente, desktop, venta, 3, 3000)
    assert completa.status_code == 200, completa.text
    assert completa.json()["tipo"] == "ANULACION"
    assert completa.json()["estado_venta"] == "ANULADA"
    assert completa.json()["importe_total_centimos"] == 3000
    stock = cliente.get(f"{API}/productos/{producto['id']}", headers=cabeceras(desktop)).json()
    assert stock["stock_actual"] == 5


def test_anulacion_tras_devolucion_parcial_exige_completar_el_saldo(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    _, venta = _vender(cliente, desktop, precio=1000, cantidad=3, descuento=1000)
    assert _devolver(cliente, desktop, venta, 1, 666).status_code == 201

    incompleta = _anular(cliente, desktop, venta, 1, 667)
    assert incompleta.status_code == 422
    assert incompleta.json()["error"]["codigo"] == "ANULACION_INCOMPLETA"

    saldo = _anular(cliente, desktop, venta, 2, 1334)
    assert saldo.status_code == 200, saldo.text
    assert saldo.json()["tipo"] == "TOTAL"
    assert saldo.json()["estado_venta"] == "DEVUELTA_TOTAL"


def test_importe_fuera_de_rango_se_rechaza_sin_error_interno(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    """Regresión H-18: el subtotal por encima de NUMERIC(12,2) daba 500."""
    categoria = crear_categoria(cliente, desktop)
    producto = crear_producto(
        cliente, desktop, categoria_id=categoria["id"], precio=999_999_999_999, stock=5
    )
    respuesta = cliente.post(
        f"{API}/ventas",
        json=_cuerpo_venta(
            producto,
            cantidad=2,
            descuento=0,
            pagos=[{"metodo": "YAPE", "importe_centimos": 999_999_999_999}],
        ),
        headers=cabeceras(desktop),
    )
    assert respuesta.status_code == 422, respuesta.text
    assert respuesta.json()["error"]["codigo"] == "IMPORTE_FUERA_DE_RANGO"


def test_anulacion_publica_venta_anulada_en_el_feed(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    producto = _producto(cliente, desktop)
    venta = cliente.post(
        f"{API}/ventas", json=_cuerpo_venta(producto), headers=cabeceras(desktop)
    ).json()
    detalle = venta["detalles"][0]
    anulacion = cliente.post(
        f"{API}/ventas/{venta['id']}/anular",
        json={
            "id_anulacion": str(uuid.uuid4()),
            "motivo": "Cliente desistió",
            "detalles": [
                {
                    "detalle_venta_id": detalle["id"],
                    "cantidad": detalle["cantidad"],
                    "reingresa_stock": True,
                }
            ],
            "reembolsos": [
                {"metodo": p["metodo"], "importe_centimos": p["importe_centimos"]}
                for p in venta["pagos"]
            ],
        },
        headers=cabeceras(desktop),
    )
    assert anulacion.status_code == 200, anulacion.text
    assert anulacion.json()["estado_venta"] == "ANULADA"

    pull = cliente.get(f"{API}/sync/pull", params={"cursor": 0}, headers=cabeceras(desktop))
    assert pull.status_code == 200, pull.text
    estados = [
        cambio["contenido"]["estado"]
        for grupo in pull.json()["grupos"]
        for cambio in grupo["cambios"]
        if cambio["entidad"] == "venta" and cambio["entidad_id"] == venta["id"]
    ]
    # El último cambio de la venta es el de la anulación, nunca DEVUELTA_TOTAL.
    assert estados[-1] == "ANULADA"
    assert "DEVUELTA_TOTAL" not in estados
