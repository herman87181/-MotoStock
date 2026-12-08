"""Regresiones del bloque 10 de la auditoría (P2 y P3)."""

from __future__ import annotations

import uuid
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from fastapi.testclient import TestClient

from tests.integration.apoyo import (
    auth,
    cabeceras,
    crear_categoria,
    crear_producto,
    registrar_venta,
)

API = "/api/v1"
pytestmark = pytest.mark.integration


def _producto(cliente: TestClient, sesion: dict[str, Any], **kw: Any) -> dict[str, Any]:
    categoria = crear_categoria(cliente, sesion, f"Cat {uuid.uuid4().hex[:6]}")
    return crear_producto(cliente, sesion, categoria_id=categoria["id"], **kw)


def _stock(cliente: TestClient, sesion: dict[str, Any], producto_id: str) -> int:
    return int(
        cliente.get(f"{API}/productos/{producto_id}", headers=auth(sesion)).json()["stock_actual"]
    )


# H-19 -------------------------------------------------------------------------------


def test_venta_online_con_fecha_fuera_de_tolerancia(
    cliente: TestClient, desktop: dict[str, Any], monkeypatch: pytest.MonkeyPatch
) -> None:
    producto = _producto(cliente, desktop)
    vieja = (datetime.now(UTC) - timedelta(days=365)).isoformat()
    rechazo = registrar_venta(cliente, desktop, producto=producto, fecha=vieja)
    assert rechazo.status_code == 422, rechazo.text
    assert rechazo.json()["error"]["codigo"] == "FECHA_FUERA_DE_TOLERANCIA"
    assert _stock(cliente, desktop, producto["id"]) == 10

    # Un reintento tardío de una venta ya aceptada devuelve su recibo aunque su fecha
    # ya no esté dentro de la tolerancia (el recibo se consulta antes).
    reciente = (datetime.now(UTC) - timedelta(minutes=5)).isoformat()
    clave = uuid.uuid4()
    cuerpo: dict[str, Any] = {
        "id": str(uuid.uuid4()),
        "productos": [
            {
                "producto_id": producto["id"],
                "cantidad": 1,
                "precio_unitario_centimos": producto["precio_venta_centimos"],
                "version_producto": producto["version"],
            }
        ],
        "descuento_centimos": 0,
        "pagos": [{"metodo": "EFECTIVO", "importe_centimos": 1000, "recibido_centimos": 1000}],
        "fecha": reciente,
    }
    primera = cliente.post(f"{API}/ventas", json=cuerpo, headers=cabeceras(desktop, clave=clave))
    assert primera.status_code == 201, primera.text
    import app.core.operaciones as operaciones

    monkeypatch.setattr(operaciones, "TOLERANCIA_FECHA_ONLINE", timedelta(minutes=1))
    repetida = cliente.post(f"{API}/ventas", json=cuerpo, headers=cabeceras(desktop, clave=clave))
    assert repetida.status_code == 201, repetida.text
    assert repetida.json() == primera.json()
    assert _stock(cliente, desktop, producto["id"]) == 9


# H-21 -------------------------------------------------------------------------------


def test_devolucion_separa_aptas_y_danadas_de_una_linea(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    producto = _producto(cliente, desktop, precio=1000, stock=5)
    venta = registrar_venta(cliente, desktop, producto=producto, cantidad=3, descuento=1).json()
    detalle = venta["detalles"][0]["id"]
    respuesta = cliente.post(
        f"{API}/ventas/{venta['id']}/devoluciones",
        json={
            "id": str(uuid.uuid4()),
            "motivo": "Dos en buen estado y una rota",
            "detalles": [
                {"detalle_venta_id": detalle, "cantidad": 2, "reingresa_stock": True},
                {"detalle_venta_id": detalle, "cantidad": 1, "reingresa_stock": False},
            ],
            "reembolsos": [{"metodo": "EFECTIVO", "importe_centimos": 2999}],
        },
        headers=cabeceras(desktop),
    )
    assert respuesta.status_code == 201, respuesta.text
    assert respuesta.json()["importe_total_centimos"] == 2999
    assert _stock(cliente, desktop, producto["id"]) == 5 - 3 + 2
    repetido = cliente.post(
        f"{API}/ventas/{venta['id']}/devoluciones",
        json={
            "id": str(uuid.uuid4()),
            "motivo": "Duplicado",
            "detalles": [
                {"detalle_venta_id": detalle, "cantidad": 1, "reingresa_stock": True},
            ],
            "reembolsos": [],
        },
        headers=cabeceras(desktop),
    )
    assert repetido.status_code == 409
    assert repetido.json()["error"]["codigo"] == "CANTIDAD_EXCEDIDA"


# H-22 y H-25 ------------------------------------------------------------------------


def test_conteo_se_rebasa_al_volver_a_contar_y_ajuste_determinista(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    producto = _producto(cliente, desktop, stock=10)
    conteo = cliente.post(
        f"{API}/inventario/conteos",
        json={"id": str(uuid.uuid4()), "tipo": "PARCIAL", "producto_ids": [producto["id"]]},
        headers=cabeceras(desktop),
    ).json()

    def contar(version: int, cantidad: int) -> dict[str, Any]:
        respuesta = cliente.patch(
            f"{API}/inventario/conteos/{conteo['id']}/detalles",
            json={
                "version_esperada": version,
                "detalles": [{"producto_id": producto["id"], "cantidad_contada": cantidad}],
            },
            headers=cabeceras(desktop),
        )
        assert respuesta.status_code == 200, respuesta.text
        return dict(respuesta.json())

    def confirmar(version: int) -> Any:
        return cliente.post(
            f"{API}/inventario/conteos/{conteo['id']}/confirmar",
            json={"version_esperada": version, "motivo": "Conteo físico"},
            headers=cabeceras(desktop),
        )

    contado = contar(conteo["version"], 9)
    # Se vende una unidad después de contar: el conteo queda obsoleto (AC-08).
    assert registrar_venta(cliente, desktop, producto=producto).status_code == 201
    obsoleto = confirmar(contado["version"])
    assert obsoleto.status_code == 409
    assert obsoleto.json()["error"]["codigo"] == "VERSION_STOCK_OBSOLETA"

    # Se vuelve a contar: la base pasa al stock vigente (9) y el delta es real.
    recontado = contar(contado["version"], 7)
    assert recontado["detalles"][0]["stock_esperado"] == 9
    confirmado = confirmar(recontado["version"])
    assert confirmado.status_code == 200, confirmado.text
    assert _stock(cliente, desktop, producto["id"]) == 7
    esperado = uuid.uuid5(uuid.UUID("5d0c3a5e-6f61-4c3c-9a9b-6d6f746f7374"), conteo["id"])
    assert confirmado.json()["operacion_ajuste_id"] == str(esperado)


# H-27 y H-30 ------------------------------------------------------------------------


def _asociar(
    cliente: TestClient, sesion: dict[str, Any], producto: dict[str, Any], codigo: str, formato: str
) -> Any:
    actual = cliente.get(f"{API}/productos/{producto['id']}", headers=auth(sesion)).json()
    return cliente.post(
        f"{API}/productos/{producto['id']}/codigos",
        json={
            "id": str(uuid.uuid4()),
            "codigo": codigo,
            "formato": formato,
            "version_esperada": actual["version"],
        },
        headers=cabeceras(sesion),
    )


def test_codigos_validan_checksum_y_equivalencia_upc_ean(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    producto = _producto(cliente, desktop)
    otro = _producto(cliente, desktop)
    malo = _asociar(cliente, desktop, producto, "0012345678906", "EAN_13")
    assert malo.status_code == 422, malo.text
    assert malo.json()["error"]["codigo"] == "VALIDACION_FALLIDA"
    desconocido = _asociar(cliente, desktop, producto, "ABC", "QR_INVENTADO")
    assert desconocido.status_code == 422

    # Los delimitadores de transporte del lector se quitan; los ceros se conservan.
    bueno = _asociar(cliente, desktop, producto, "0012345678905\r\n", "EAN_13")
    assert bueno.status_code == 201, bueno.text
    assert bueno.json()["codigo"] == "0012345678905"

    # El mismo artículo en UPC-A es un duplicado, también en otro producto.
    duplicado = _asociar(cliente, desktop, otro, "012345678905", "UPC_A")
    assert duplicado.status_code == 409
    assert duplicado.json()["error"]["codigo"] == "CODIGO_DUPLICADO"

    encontrado = cliente.get(
        f"{API}/codigos/buscar", params={"codigo": "012345678905"}, headers=auth(desktop)
    )
    assert encontrado.status_code == 200, encontrado.text
    assert encontrado.json()["producto"]["id"] == producto["id"]
    assert encontrado.json()["codigo"]["codigo"] == "0012345678905"


# H-26 y AC-35 -----------------------------------------------------------------------


def test_openapi_declara_error_uniforme_en_todas_las_operaciones(cliente: TestClient) -> None:
    esquema = cliente.get("/openapi.json").json()
    faltantes = [
        f"{metodo.upper()} {ruta}"
        for ruta, operaciones in esquema["paths"].items()
        if "/health/" not in ruta
        for metodo, operacion in operaciones.items()
        if operacion.get("responses", {})
        .get("422", {})
        .get("content", {})
        .get("application/json", {})
        .get("schema", {})
        .get("$ref")
        != "#/components/schemas/ErrorRespuesta"
    ]
    assert faltantes == []


def test_error_de_schema_usa_el_sobre_uniforme(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    respuesta = cliente.post(
        f"{API}/categorias", json={"id": "no-es-uuid", "nombre": 5}, headers=cabeceras(desktop)
    )
    assert respuesta.status_code == 422
    error = respuesta.json()["error"]
    assert error["codigo"] == "VALIDACION_FALLIDA"
    assert {e["campo"] for e in error["detalles"]["errores"]} >= {"body.id", "body.nombre"}
