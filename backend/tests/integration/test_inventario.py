"""Pruebas de inventario: entradas, salidas, ajustes, reversas y conteos."""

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


def _producto(cliente: TestClient, sesion: dict[str, Any], **kwargs: Any) -> dict[str, Any]:
    categoria = crear_categoria(cliente, sesion)
    return crear_producto(cliente, sesion, categoria_id=categoria["id"], **kwargs)


def test_entrada_salida_ajuste_y_reversa(cliente: TestClient, desktop: dict[str, Any]) -> None:
    producto = _producto(cliente, desktop, stock=10)

    entrada = cliente.post(
        f"{API}/inventario/entradas",
        json={
            "id": str(uuid.uuid4()),
            "proveedor": "Proveedor SAC",
            "productos": [{"producto_id": producto["id"], "cantidad": 5}],
        },
        headers=cabeceras(desktop),
    )
    assert entrada.status_code == 201, entrada.text
    cuerpo_entrada = entrada.json()
    assert cuerpo_entrada["tipo"] == "ENTRADA"
    assert cuerpo_entrada["movimientos"][0]["stock_resultante"] == 15

    actual = cliente.get(f"{API}/productos/{producto['id']}", headers=cabeceras(desktop)).json()
    assert actual["stock_actual"] == 15
    assert actual["version_stock"] == 2

    salida = cliente.post(
        f"{API}/inventario/salidas",
        json={
            "id": str(uuid.uuid4()),
            "tipo": "PERDIDA_DANO",
            "motivo": "Producto dañado",
            "productos": [{"producto_id": producto["id"], "cantidad": 3}],
        },
        headers=cabeceras(desktop),
    )
    assert salida.status_code == 201, salida.text
    assert salida.json()["movimientos"][0]["cantidad"] == -3

    insuficiente = cliente.post(
        f"{API}/inventario/salidas",
        json={
            "id": str(uuid.uuid4()),
            "tipo": "DEVOLUCION_PROVEEDOR",
            "motivo": "Retiro",
            "productos": [{"producto_id": producto["id"], "cantidad": 999}],
        },
        headers=cabeceras(desktop),
    )
    assert insuficiente.status_code == 409
    assert insuficiente.json()["error"]["codigo"] == "STOCK_INSUFICIENTE"

    actual = cliente.get(f"{API}/productos/{producto['id']}", headers=cabeceras(desktop)).json()
    ajuste = cliente.post(
        f"{API}/inventario/ajustes",
        json={
            "id": str(uuid.uuid4()),
            "motivo": "Ajuste por auditoría",
            "productos": [
                {
                    "producto_id": producto["id"],
                    "delta": -2,
                    "version_stock": actual["version_stock"],
                }
            ],
        },
        headers=cabeceras(desktop),
    )
    assert ajuste.status_code == 201, ajuste.text
    assert ajuste.json()["movimientos"][0]["stock_resultante"] == 10

    reversa = cliente.post(
        f"{API}/inventario/operaciones/{cuerpo_entrada['id']}/revertir",
        json={"id_reversa": str(uuid.uuid4()), "motivo": "Error de digitación"},
        headers=cabeceras(desktop),
    )
    assert reversa.status_code == 200, reversa.text
    assert reversa.json()["tipo"] == "REVERSA"
    assert reversa.json()["movimientos"][0]["stock_resultante"] == 5

    repetida = cliente.post(
        f"{API}/inventario/operaciones/{cuerpo_entrada['id']}/revertir",
        json={"id_reversa": str(uuid.uuid4()), "motivo": "Otra vez"},
        headers=cabeceras(desktop),
    )
    assert repetida.status_code == 409
    assert repetida.json()["error"]["codigo"] == "OPERACION_YA_REVERTIDA"


def test_alertas_de_stock(cliente: TestClient, desktop: dict[str, Any]) -> None:
    categoria = crear_categoria(cliente, desktop, "Alertas")
    bajo = crear_producto(
        cliente,
        desktop,
        categoria_id=categoria["id"],
        nombre="Filtro",
        stock=2,
        stock_minimo=5,
    )
    agotado = crear_producto(
        cliente,
        desktop,
        categoria_id=categoria["id"],
        nombre="Aceite",
        stock=0,
    )
    normal = crear_producto(
        cliente,
        desktop,
        categoria_id=categoria["id"],
        nombre="Cadena",
        stock=50,
        stock_minimo=5,
    )
    respuesta = cliente.get(f"{API}/inventario/alertas", headers=cabeceras(desktop))
    assert respuesta.status_code == 200, respuesta.text
    ids = {item["producto_id"] for item in respuesta.json()["items"]}
    assert bajo["id"] in ids
    assert agotado["id"] in ids
    assert normal["id"] not in ids


def test_conteo_parcial_confirma_ajuste(cliente: TestClient, desktop: dict[str, Any]) -> None:
    producto = _producto(cliente, desktop, stock=10)
    creado = cliente.post(
        f"{API}/inventario/conteos",
        json={
            "id": str(uuid.uuid4()),
            "tipo": "PARCIAL",
            "producto_ids": [producto["id"]],
        },
        headers=cabeceras(desktop),
    )
    assert creado.status_code == 201, creado.text
    conteo = creado.json()
    assert conteo["estado"] == "EN_CURSO"
    assert conteo["detalles"][0]["stock_esperado"] == 10

    editado = cliente.patch(
        f"{API}/inventario/conteos/{conteo['id']}/detalles",
        json={
            "version_esperada": conteo["version"],
            "detalles": [{"producto_id": producto["id"], "cantidad_contada": 8}],
        },
        headers=cabeceras(desktop),
    )
    assert editado.status_code == 200, editado.text
    assert editado.json()["version"] == conteo["version"] + 1

    confirmado = cliente.post(
        f"{API}/inventario/conteos/{conteo['id']}/confirmar",
        json={
            "version_esperada": editado.json()["version"],
            "motivo": "Conteo físico",
        },
        headers=cabeceras(desktop),
    )
    assert confirmado.status_code == 200, confirmado.text
    assert confirmado.json()["estado"] == "CONFIRMADO"
    assert confirmado.json()["operacion_ajuste_id"] is not None

    actual = cliente.get(f"{API}/productos/{producto['id']}", headers=cabeceras(desktop)).json()
    assert actual["stock_actual"] == 8


def test_conteo_cancelado_no_cambia_stock(cliente: TestClient, desktop: dict[str, Any]) -> None:
    producto = _producto(cliente, desktop, stock=4)
    conteo = cliente.post(
        f"{API}/inventario/conteos",
        json={
            "id": str(uuid.uuid4()),
            "tipo": "PARCIAL",
            "producto_ids": [producto["id"]],
        },
        headers=cabeceras(desktop),
    ).json()
    cancelado = cliente.post(
        f"{API}/inventario/conteos/{conteo['id']}/cancelar",
        json={"version_esperada": conteo["version"]},
        headers=cabeceras(desktop),
    )
    assert cancelado.status_code == 200, cancelado.text
    assert cancelado.json()["estado"] == "CANCELADO"
    actual = cliente.get(f"{API}/productos/{producto['id']}", headers=cabeceras(desktop)).json()
    assert actual["stock_actual"] == 4
