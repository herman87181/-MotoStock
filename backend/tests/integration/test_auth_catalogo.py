"""Pruebas de autenticación, sesión y catálogo."""

from __future__ import annotations

import uuid
from typing import Any

import pytest
from fastapi.testclient import TestClient

from tests.integration.apoyo import (
    PASSWORD,
    cabeceras,
    crear_categoria,
    crear_producto,
    iniciar_sesion,
)

API = "/api/v1"
pytestmark = pytest.mark.integration


def test_login_me_y_autoridad(cliente: TestClient, propietario: object) -> None:
    sesion = iniciar_sesion(cliente, tipo="DESKTOP")
    assert sesion["control"]["estado"] == "DESKTOP_ACTIVE"
    assert sesion["refresh_token"]

    respuesta = cliente.get(
        f"{API}/auth/me",
        headers={"Authorization": f"Bearer {sesion['access_token']}"},
    )
    assert respuesta.status_code == 200, respuesta.text
    cuerpo = respuesta.json()
    assert cuerpo["tiene_autoridad"] is True
    assert cuerpo["usuario"]["nombre_usuario"] == "propietario"


def test_refresh_rotacion_y_reutilizacion(cliente: TestClient, propietario: object) -> None:
    sesion = iniciar_sesion(cliente)
    original = sesion["refresh_token"]
    primera = cliente.post(f"{API}/auth/refresh", json={"refresh_token": original})
    assert primera.status_code == 200, primera.text
    nueva = primera.json()
    assert nueva["refresh_token"] != original

    reuso = cliente.post(f"{API}/auth/refresh", json={"refresh_token": original})
    assert reuso.status_code == 401
    assert reuso.json()["error"]["codigo"] == "REFRESH_REUTILIZADO"

    # La familia completa quedó revocada, incluido el token recién emitido.
    tras_reuso = cliente.post(f"{API}/auth/refresh", json={"refresh_token": nueva["refresh_token"]})
    assert tras_reuso.status_code == 401


def test_logout_bloqueado_con_control(cliente: TestClient, propietario: object) -> None:
    sesion = iniciar_sesion(cliente)
    respuesta = cliente.post(
        f"{API}/auth/logout",
        headers={"Authorization": f"Bearer {sesion['access_token']}"},
    )
    assert respuesta.status_code == 409
    assert respuesta.json()["error"]["codigo"] == "CONTROL_ACTIVO"


def test_cambio_password_revoca_y_permite_nuevo_login(
    cliente: TestClient, propietario: object
) -> None:
    sesion = iniciar_sesion(cliente)
    respuesta = cliente.post(
        f"{API}/auth/change-password",
        json={"password_actual": PASSWORD, "password_nuevo": "NuevaClaveSegura456!"},
        headers={"Authorization": f"Bearer {sesion['access_token']}"},
    )
    assert respuesta.status_code == 204, respuesta.text

    sesion_vieja = cliente.get(
        f"{API}/auth/me",
        headers={"Authorization": f"Bearer {sesion['access_token']}"},
    )
    assert sesion_vieja.status_code == 401

    # El usuario sigue teniendo el dispositivo; el login reutiliza la instalación.
    dispositivo = sesion["dispositivo"]["id"]
    nuevo = cliente.post(
        f"{API}/auth/login",
        json={
            "nombre_usuario": "propietario",
            "password": "NuevaClaveSegura456!",
            "dispositivo": {
                "id": dispositivo,
                "tipo": "DESKTOP",
                "nombre": "PC principal",
            },
        },
    )
    assert nuevo.status_code == 200, nuevo.text


def test_catalogo_producto_listado_busqueda_y_kardex(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    categoria = crear_categoria(cliente, desktop, "Frenos")
    producto = crear_producto(
        cliente,
        desktop,
        categoria_id=categoria["id"],
        nombre="Pastillas de freno",
        precio=4590,
        stock=7,
    )
    assert producto["stock_actual"] == 7
    assert producto["codigo_interno"].startswith("MS-")
    codigos = producto["codigos"]
    assert len(codigos) == 1
    assert codigos[0]["formato"] == "CODE_128"

    listado = cliente.get(f"{API}/productos", headers=cabeceras(desktop))
    assert listado.status_code == 200
    assert [p["id"] for p in listado.json()["items"]] == [producto["id"]]

    busqueda = cliente.get(
        f"{API}/codigos/buscar",
        params={"codigo": codigos[0]["codigo"]},
        headers=cabeceras(desktop),
    )
    assert busqueda.status_code == 200, busqueda.text
    assert busqueda.json()["producto"]["id"] == producto["id"]

    kardex = cliente.get(f"{API}/productos/{producto['id']}/kardex", headers=cabeceras(desktop))
    assert kardex.status_code == 200, kardex.text
    movimientos = kardex.json()["items"]
    assert len(movimientos) == 1
    assert movimientos[0]["tipo_operacion"] == "STOCK_INICIAL"
    assert movimientos[0]["cantidad"] == 7


def test_edicion_con_version_obsoleta(cliente: TestClient, desktop: dict[str, Any]) -> None:
    categoria = crear_categoria(cliente, desktop)
    producto = crear_producto(cliente, desktop, categoria_id=categoria["id"])

    primera = cliente.patch(
        f"{API}/productos/{producto['id']}",
        json={"version_esperada": producto["version"], "nombre": "Bujía NGK"},
        headers=cabeceras(desktop),
    )
    assert primera.status_code == 200, primera.text
    assert primera.json()["version"] == producto["version"] + 1

    obsoleta = cliente.patch(
        f"{API}/productos/{producto['id']}",
        json={"version_esperada": producto["version"], "nombre": "Bujía NGK 2"},
        headers=cabeceras(desktop),
    )
    assert obsoleta.status_code == 409
    assert obsoleta.json()["error"]["codigo"] == "VERSION_OBSOLETA"


def test_no_desactivar_categoria_con_productos_activos(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    categoria = crear_categoria(cliente, desktop)
    crear_producto(cliente, desktop, categoria_id=categoria["id"])

    respuesta = cliente.post(
        f"{API}/categorias/{categoria['id']}/desactivar",
        json={"version_esperada": categoria["version"]},
        headers=cabeceras(desktop),
    )
    assert respuesta.status_code == 409
    assert respuesta.json()["error"]["codigo"] == "CATEGORIA_CON_PRODUCTOS"


def test_idempotencia_catalogo(cliente: TestClient, desktop: dict[str, Any]) -> None:
    clave = uuid.uuid4()
    cuerpo = {"id": str(uuid.uuid4()), "nombre": "Lubricantes"}
    primera = cliente.post(
        f"{API}/categorias", json=cuerpo, headers=cabeceras(desktop, clave=clave)
    )
    segunda = cliente.post(
        f"{API}/categorias", json=cuerpo, headers=cabeceras(desktop, clave=clave)
    )
    assert primera.status_code == 201
    assert segunda.status_code == 201
    assert primera.json() == segunda.json()

    conflicto = cliente.post(
        f"{API}/categorias",
        json={**cuerpo, "nombre": "Otro"},
        headers=cabeceras(desktop, clave=clave),
    )
    assert conflicto.status_code == 409
    assert conflicto.json()["error"]["codigo"] == "IDEMPOTENCIA_CONFLICTO"
