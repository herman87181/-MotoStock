"""Pruebas de autoridad exclusiva y transferencia de control."""

from __future__ import annotations

import uuid
from typing import Any

import pytest
from fastapi.testclient import TestClient

from tests.integration.apoyo import cabeceras, crear_categoria, iniciar_sesion

API = "/api/v1"
pytestmark = pytest.mark.integration


def test_movil_sin_autoridad_no_escribe(cliente: TestClient, desktop: dict[str, Any]) -> None:
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    respuesta = cliente.post(
        f"{API}/categorias",
        json={"id": str(uuid.uuid4()), "nombre": "Sin permiso"},
        headers=cabeceras(movil),
    )
    assert respuesta.status_code == 409
    assert respuesta.json()["error"]["codigo"] == "SIN_AUTORIDAD"


def test_transferencia_completa_ida_y_vuelta(cliente: TestClient, desktop: dict[str, Any]) -> None:
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    desktop_id = desktop["dispositivo"]["id"]
    movil_id = movil["dispositivo"]["id"]

    solicitud = cliente.post(
        f"{API}/control/request",
        json={
            "transferencia_id": str(uuid.uuid4()),
            "destino_id": movil_id,
            "version_esperada": desktop["control_version"],
        },
        headers={"Authorization": f"Bearer {desktop['access_token']}"},
    )
    assert solicitud.status_code == 200, solicitud.text
    estado = solicitud.json()
    assert estado["estado"] == "TRANSFERRING"
    assert estado["transferencia"]["etapa"] == "PREPARANDO_DESTINO"
    transferencia_id = estado["transferencia"]["transferencia_id"]
    version = estado["version_control"]

    liberado = cliente.post(
        f"{API}/control/release",
        json={
            "transferencia_id": transferencia_id,
            "version_control": version,
            "sin_pendientes": True,
        },
        headers={"Authorization": f"Bearer {desktop['access_token']}"},
    )
    assert liberado.status_code == 200, liberado.text
    assert liberado.json()["transferencia"]["etapa"] == "ORIGEN_LIBERADO"

    requerido = estado["transferencia"]["cursor_requerido"] or 0
    activado = cliente.post(
        f"{API}/control/activate",
        json={
            "transferencia_id": transferencia_id,
            "version_control": version,
            "cursor_aplicado": requerido,
        },
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    )
    assert activado.status_code == 200, activado.text
    assert activado.json()["estado"] == "MOBILE_ACTIVE"
    assert activado.json()["dispositivo_autorizado_id"] == movil_id
    movil["control_version"] = activado.json()["version_control"]

    # El móvil ya tiene autoridad.
    crear_categoria(cliente, movil, "Autorizado")

    # Regreso del control al escritorio.
    regreso = cliente.post(
        f"{API}/control/request",
        json={
            "transferencia_id": str(uuid.uuid4()),
            "destino_id": desktop_id,
            "version_esperada": movil["control_version"],
        },
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    )
    assert regreso.status_code == 200, regreso.text
    cuerpo_regreso = regreso.json()
    assert cuerpo_regreso["transferencia"]["etapa"] == "DRENANDO_MOVIL"
    transferencia_regreso = cuerpo_regreso["transferencia"]["transferencia_id"]
    version_regreso = cuerpo_regreso["version_control"]

    liberado_movil = cliente.post(
        f"{API}/control/release",
        json={
            "transferencia_id": transferencia_regreso,
            "version_control": version_regreso,
            "sin_pendientes": True,
        },
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    )
    assert liberado_movil.status_code == 200, liberado_movil.text

    activado_desktop = cliente.post(
        f"{API}/control/activate",
        json={
            "transferencia_id": transferencia_regreso,
            "version_control": version_regreso,
            "cursor_aplicado": 0,
        },
        headers={"Authorization": f"Bearer {desktop['access_token']}"},
    )
    assert activado_desktop.status_code == 200, activado_desktop.text
    assert activado_desktop.json()["estado"] == "DESKTOP_ACTIVE"

    estado_actual = cliente.get(
        f"{API}/control/status",
        headers={"Authorization": f"Bearer {desktop['access_token']}"},
    )
    assert estado_actual.status_code == 200
    assert estado_actual.json()["dispositivo_autorizado_id"] == desktop_id


def test_no_se_puede_liberar_con_pendientes(cliente: TestClient, desktop: dict[str, Any]) -> None:
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    solicitud = cliente.post(
        f"{API}/control/request",
        json={
            "transferencia_id": str(uuid.uuid4()),
            "destino_id": movil["dispositivo"]["id"],
            "version_esperada": desktop["control_version"],
        },
        headers={"Authorization": f"Bearer {desktop['access_token']}"},
    ).json()
    respuesta = cliente.post(
        f"{API}/control/release",
        json={
            "transferencia_id": solicitud["transferencia"]["transferencia_id"],
            "version_control": solicitud["version_control"],
            "sin_pendientes": False,
        },
        headers={"Authorization": f"Bearer {desktop['access_token']}"},
    )
    assert respuesta.status_code == 409
    assert respuesta.json()["error"]["codigo"] == "PENDIENTES_LOCALES"
