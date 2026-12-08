"""Pruebas de autoridad exclusiva y transferencia de control."""

from __future__ import annotations

import uuid
from datetime import UTC, datetime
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
            "generacion_servidor": desktop["generacion"],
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
            "generacion_servidor": desktop["generacion"],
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
            "generacion_servidor": movil["generacion"],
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
            "generacion_servidor": movil["generacion"],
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
            "generacion_servidor": movil["generacion"],
            "secuencia_final": 0,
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
            "generacion_servidor": desktop["generacion"],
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
            "generacion_servidor": desktop["generacion"],
        },
        headers={"Authorization": f"Bearer {desktop['access_token']}"},
    ).json()
    respuesta = cliente.post(
        f"{API}/control/release",
        json={
            "transferencia_id": solicitud["transferencia"]["transferencia_id"],
            "version_control": solicitud["version_control"],
            "generacion_servidor": desktop["generacion"],
            "sin_pendientes": False,
        },
        headers={"Authorization": f"Bearer {desktop['access_token']}"},
    )
    assert respuesta.status_code == 409
    assert respuesta.json()["error"]["codigo"] == "PENDIENTES_LOCALES"


def _auth(sesion: dict[str, Any]) -> dict[str, str]:
    return {"Authorization": f"Bearer {sesion['access_token']}"}


def _push_categoria(
    cliente: TestClient, movil: dict[str, Any], *, secuencia: int, version: int
) -> dict[str, Any]:
    respuesta = cliente.post(
        f"{API}/sync/push",
        json={
            "operaciones": [
                {
                    "id": str(uuid.uuid4()),
                    "tipo": "CREAR_CATEGORIA",
                    "secuencia_local": secuencia,
                    "version_control": version,
                    "generacion_servidor": movil["generacion"],
                    "fecha_dispositivo": datetime.now(UTC).isoformat(),
                    "contenido": {"id": str(uuid.uuid4()), "nombre": f"Offline {secuencia}"},
                }
            ]
        },
        headers=_auth(movil),
    )
    assert respuesta.status_code == 200, respuesta.text
    return dict(respuesta.json()["resultados"][0])


def _release(
    cliente: TestClient,
    movil: dict[str, Any],
    transferencia: dict[str, Any],
    secuencia_final: int | None,
) -> Any:
    cuerpo: dict[str, Any] = {
        "transferencia_id": transferencia["transferencia"]["transferencia_id"],
        "version_control": transferencia["version_control"],
        "generacion_servidor": movil["generacion"],
        "sin_pendientes": True,
    }
    if secuencia_final is not None:
        cuerpo["secuencia_final"] = secuencia_final
    return cliente.post(f"{API}/control/release", json=cuerpo, headers=_auth(movil))


def test_drenaje_movil_a_pc_con_release_verificado(
    cliente: TestClient, propietario: object
) -> None:
    """Regresión H-06/H-24 y drenaje de la época del móvil."""
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    epoca = movil["control_version"]
    assert movil["control"]["estado"] == "MOBILE_ACTIVE"
    assert _push_categoria(cliente, movil, secuencia=1, version=epoca)["estado"] == "PROCESADA"
    pc = iniciar_sesion(cliente, tipo="DESKTOP", nombre="PC")

    transferencia = cliente.post(
        f"{API}/control/request",
        json={
            "transferencia_id": str(uuid.uuid4()),
            "destino_id": pc["dispositivo"]["id"],
            "version_esperada": epoca,
            "generacion_servidor": movil["generacion"],
        },
        headers=_auth(movil),
    ).json()
    assert transferencia["transferencia"]["etapa"] == "DRENANDO_MOVIL"
    assert transferencia["version_control"] == epoca + 1

    # Durante el drenaje no se aceptan escrituras REST nuevas del móvil (H-24).
    rest = cliente.post(
        f"{API}/categorias",
        json={"id": str(uuid.uuid4()), "nombre": "REST en drenaje"},
        headers=cabeceras(movil, version=transferencia["version_control"]),
    )
    assert rest.status_code == 409
    assert rest.json()["error"]["codigo"] == "TRANSFERENCIA_EN_CURSO"

    # El móvil drena lo que registró offline con su época.
    assert _push_categoria(cliente, movil, secuencia=2, version=epoca)["estado"] == "PROCESADA"
    nueva_epoca = _push_categoria(
        cliente, movil, secuencia=1, version=transferencia["version_control"]
    )
    assert nueva_epoca["estado"] == "NO_PROCESADA"
    assert nueva_epoca["error"]["codigo"] == "TRANSFERENCIA_EN_CURSO"

    # El release ya no confía en sin_pendientes: exige y verifica la secuencia final.
    sin_final = _release(cliente, movil, transferencia, None)
    assert sin_final.status_code == 422, sin_final.text
    assert sin_final.json()["error"]["codigo"] == "SECUENCIA_FINAL_REQUERIDA"
    for declarada in (3, 1):
        incompleta = _release(cliente, movil, transferencia, declarada)
        assert incompleta.status_code == 409, incompleta.text
        assert incompleta.json()["error"]["codigo"] == "SECUENCIA_INCOMPLETA"
    liberada = _release(cliente, movil, transferencia, 2)
    assert liberada.status_code == 200, liberada.text
    assert liberada.json()["transferencia"]["secuencia_liberada"] == 2

    tardia = _push_categoria(cliente, movil, secuencia=3, version=epoca)
    assert tardia["estado"] == "NO_PROCESADA"

    activada = cliente.post(
        f"{API}/control/activate",
        json={
            "transferencia_id": transferencia["transferencia"]["transferencia_id"],
            "version_control": transferencia["version_control"],
            "generacion_servidor": pc["generacion"],
            "cursor_aplicado": 0,
        },
        headers=_auth(pc),
    )
    assert activada.status_code == 200, activada.text
    assert activada.json()["estado"] == "DESKTOP_ACTIVE"


def test_release_movil_con_conflicto_abierto_se_rechaza(
    cliente: TestClient, propietario: object
) -> None:
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    epoca = movil["control_version"]
    respuesta = cliente.post(
        f"{API}/sync/push",
        json={
            "operaciones": [
                {
                    "id": str(uuid.uuid4()),
                    "tipo": "CREAR_CATEGORIA",
                    "secuencia_local": 1,
                    "version_control": epoca,
                    "generacion_servidor": movil["generacion"],
                    "fecha_dispositivo": datetime.now(UTC).isoformat(),
                    "contenido": {"id": "no-es-uuid", "nombre": "Mal"},
                }
            ]
        },
        headers=_auth(movil),
    )
    assert respuesta.json()["resultados"][0]["estado"] == "CONFLICTO"
    pc = iniciar_sesion(cliente, tipo="DESKTOP", nombre="PC")
    transferencia = cliente.post(
        f"{API}/control/request",
        json={
            "transferencia_id": str(uuid.uuid4()),
            "destino_id": pc["dispositivo"]["id"],
            "version_esperada": epoca,
            "generacion_servidor": movil["generacion"],
        },
        headers=_auth(movil),
    ).json()
    rechazo = _release(cliente, movil, transferencia, 1)
    assert rechazo.status_code == 409
    assert rechazo.json()["error"]["codigo"] == "CONFLICTOS_ABIERTOS"
