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
                    "generacion_servidor": sesion["generacion"],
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


def _resolver(
    cliente: TestClient, sesion: dict[str, Any], conflicto_id: uuid.UUID, recibo_id: str
) -> Any:
    return cliente.post(
        f"{API}/sync/conflicts/{conflicto_id}/resolve",
        json={
            "id_resolucion": str(uuid.uuid4()),
            "motivo": "Se vincula el recibo procesado equivalente",
            "accion": "VINCULAR_RECIBO",
            "datos": {"recibo_id": recibo_id},
        },
        headers={"Authorization": f"Bearer {sesion['access_token']}"},
    )


def test_conflicto_por_venta_reenviada_se_vincula_a_su_recibo(
    cliente: TestClient, propietario: object
) -> None:
    """Caso legítimo: la misma venta se reenvió con otro ID de operación."""
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    categoria = crear_categoria(cliente, movil)
    producto = crear_producto(cliente, movil, categoria_id=categoria["id"], precio=1000, stock=2)
    venta = _venta(producto, cantidad=1)
    original = uuid.UUID(venta["id"])
    primera = _push(
        cliente, movil, operacion_id=original, tipo="REGISTRAR_VENTA", secuencia=1, contenido=venta
    )
    assert primera["resultados"][0]["estado"] == "PROCESADA"

    reenvio = uuid.uuid4()
    duplicada = _push(
        cliente, movil, operacion_id=reenvio, tipo="REGISTRAR_VENTA", secuencia=2, contenido=venta
    )
    assert duplicada["resultados"][0]["estado"] == "CONFLICTO"
    assert duplicada["resultados"][0]["error"]["codigo"] == "VENTA_DUPLICADA"

    listado = cliente.get(
        f"{API}/sync/conflicts",
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    )
    assert listado.status_code == 200, listado.text
    assert str(reenvio) in {item["id"] for item in listado.json()["items"]}

    resolucion = _resolver(cliente, movil, reenvio, str(original))
    assert resolucion.status_code == 200, resolucion.text
    assert resolucion.json()["estado"] == "PROCESADA"

    stock = cliente.get(f"{API}/productos/{producto['id']}", headers=cabeceras(movil)).json()
    assert stock["stock_actual"] == 1


def test_vincular_recibo_ajeno_no_oculta_la_venta(cliente: TestClient, propietario: object) -> None:
    """Regresión H-03: enlazar con otra venta o con una entrada ocultaba la venta."""
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    categoria = crear_categoria(cliente, movil)
    producto = crear_producto(cliente, movil, categoria_id=categoria["id"], precio=1000, stock=2)
    otra_venta = _venta(producto, cantidad=1)
    assert (
        _push(
            cliente,
            movil,
            operacion_id=uuid.UUID(otra_venta["id"]),
            tipo="REGISTRAR_VENTA",
            secuencia=1,
            contenido=otra_venta,
        )["resultados"][0]["estado"]
        == "PROCESADA"
    )
    entrada_id = uuid.uuid4()
    entrada = cliente.post(
        f"{API}/inventario/entradas",
        json={
            "id": str(uuid.uuid4()),
            "productos": [{"producto_id": producto["id"], "cantidad": 1}],
        },
        headers=cabeceras(movil, clave=entrada_id),
    )
    assert entrada.status_code == 201, entrada.text

    venta_sin_stock = _venta(producto, cantidad=50)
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

    for recibo in (str(entrada_id), otra_venta["id"]):
        respuesta = _resolver(cliente, movil, conflicto_id, recibo)
        assert respuesta.status_code == 409, respuesta.text
        assert respuesta.json()["error"]["codigo"] == "RECIBO_NO_EQUIVALENTE"

    recibo = cliente.get(
        f"{API}/sync/operations/{conflicto_id}",
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    ).json()
    assert recibo["estado"] == "CONFLICTO"
    assert recibo["error_codigo"] == "STOCK_INSUFICIENTE"


def test_push_mal_formado_queda_en_conflicto_y_no_da_500(
    cliente: TestClient, propietario: object
) -> None:
    """Regresión H-04: un ValidationError del contenido devolvía 500 sin recibo."""
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    operacion_id = uuid.uuid4()
    contenido = {"id": str(uuid.uuid4()), "productos": "no es una lista"}
    for _ in range(2):
        resultado = _push(
            cliente,
            movil,
            operacion_id=operacion_id,
            tipo="REGISTRAR_VENTA",
            secuencia=1,
            contenido=contenido,
        )["resultados"][0]
        assert resultado["estado"] == "CONFLICTO"
        assert resultado["error"]["codigo"] == "PAYLOAD_INVALIDO"
    recibo = cliente.get(
        f"{API}/sync/operations/{operacion_id}",
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    ).json()
    assert recibo["estado"] == "CONFLICTO"
    assert recibo["error_codigo"] == "PAYLOAD_INVALIDO"
    assert recibo["error_detalle"]["errores"]


def test_conflicto_abierto_bloquea_secuencias_posteriores(
    cliente: TestClient, propietario: object
) -> None:
    """Regresión H-05: tras un conflicto se procesaba la secuencia siguiente."""
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    categoria = crear_categoria(cliente, movil)
    producto = crear_producto(cliente, movil, categoria_id=categoria["id"], stock=1)
    conflicto = _push(
        cliente,
        movil,
        operacion_id=uuid.uuid4(),
        tipo="REGISTRAR_VENTA",
        secuencia=1,
        contenido=_venta(producto, cantidad=5),
    )["resultados"][0]
    assert conflicto["estado"] == "CONFLICTO"

    siguiente_id = uuid.uuid4()
    siguiente = _push(
        cliente,
        movil,
        operacion_id=siguiente_id,
        tipo="REGISTRAR_VENTA",
        secuencia=2,
        contenido=_venta(producto, cantidad=1),
    )["resultados"][0]
    assert siguiente["estado"] == "NO_PROCESADA"
    assert siguiente["error"]["codigo"] == "CONFLICTO_PENDIENTE"
    no_hay_recibo = cliente.get(
        f"{API}/sync/operations/{siguiente_id}",
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    )
    assert no_hay_recibo.status_code == 404
    stock = cliente.get(f"{API}/productos/{producto['id']}", headers=cabeceras(movil)).json()
    assert stock["stock_actual"] == 1


def test_push_sin_autoridad_no_consume_secuencia_ni_bloquea_logout(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    """Regresión H-11: el rechazo de fencing quedaba como conflicto permanente."""
    movil = iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil")
    operacion_id = uuid.uuid4()
    resultado = _push(
        cliente,
        movil,
        operacion_id=operacion_id,
        tipo="CREAR_CATEGORIA",
        secuencia=1,
        contenido={"id": str(uuid.uuid4()), "nombre": "Sin permiso"},
    )["resultados"][0]
    assert resultado["estado"] == "NO_PROCESADA"
    assert resultado["error"]["codigo"] == "SIN_AUTORIDAD"
    recibo = cliente.get(
        f"{API}/sync/operations/{operacion_id}",
        headers={"Authorization": f"Bearer {movil['access_token']}"},
    )
    assert recibo.status_code == 404
    logout = cliente.post(
        f"{API}/auth/logout", headers={"Authorization": f"Bearer {movil['access_token']}"}
    )
    assert logout.status_code == 204, logout.text


def test_pull_lleva_el_stock_resultante_de_cada_operacion(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    """Regresión H-08: tras una venta el pull solo traía la entidad venta."""
    categoria = crear_categoria(cliente, desktop)
    producto = crear_producto(cliente, desktop, categoria_id=categoria["id"], stock=5)

    def cambios_desde(cursor: int) -> list[dict[str, Any]]:
        respuesta = cliente.get(
            f"{API}/sync/pull",
            params={"cursor": cursor},
            headers={"Authorization": f"Bearer {desktop['access_token']}"},
        )
        assert respuesta.status_code == 200, respuesta.text
        grupos = respuesta.json()["grupos"]
        assert len(grupos) == 1, "cada operación debe formar un único grupo"
        return list(grupos[0]["cambios"])

    def cursor_actual() -> int:
        estado = cliente.get(
            f"{API}/sync/status", headers={"Authorization": f"Bearer {desktop['access_token']}"}
        )
        return int(estado.json()["cursor_central"])

    def producto_en(cambios: list[dict[str, Any]]) -> dict[str, Any]:
        snapshots = [c["contenido"] for c in cambios if c["entidad"] == "producto"]
        assert len(snapshots) == 1, [c["entidad"] for c in cambios]
        return dict(snapshots[0])

    antes = cursor_actual()
    venta = cliente.post(
        f"{API}/ventas", json=_venta(producto, cantidad=2), headers=cabeceras(desktop)
    )
    assert venta.status_code == 201, venta.text
    cambios = cambios_desde(antes)
    assert {c["entidad"] for c in cambios} >= {"venta", "operacion_inventario", "producto"}
    assert producto_en(cambios)["stock_actual"] == 3

    antes = cursor_actual()
    detalle = venta.json()["detalles"][0]
    devolucion = cliente.post(
        f"{API}/ventas/{venta.json()['id']}/devoluciones",
        json={
            "id": str(uuid.uuid4()),
            "motivo": "Devuelve una",
            "detalles": [{"detalle_venta_id": detalle["id"], "cantidad": 1}],
            "reembolsos": [{"metodo": "EFECTIVO", "importe_centimos": 1000}],
        },
        headers=cabeceras(desktop),
    )
    assert devolucion.status_code == 201, devolucion.text
    cambios = cambios_desde(antes)
    assert producto_en(cambios)["stock_actual"] == 4
    assert "operacion_inventario" in {c["entidad"] for c in cambios}

    antes = cursor_actual()
    entrada = cliente.post(
        f"{API}/inventario/entradas",
        json={
            "id": str(uuid.uuid4()),
            "productos": [{"producto_id": producto["id"], "cantidad": 6}],
        },
        headers=cabeceras(desktop),
    )
    assert entrada.status_code == 201, entrada.text
    snapshot = producto_en(cambios_desde(antes))
    assert snapshot["stock_actual"] == 10
    assert snapshot["version_stock"] > producto["version_stock"]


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


def test_bootstrap_entrega_todas_las_ventas_de_30_dias_con_detalles(
    cliente_real: TestClient,
) -> None:
    """Regresión H-10: el bootstrap cortaba en 200 ventas y sin detalles ni pagos."""
    from app.core.db import get_engine
    from sqlalchemy import text

    pc = iniciar_sesion(cliente_real)
    categoria = crear_categoria(cliente_real, pc)
    estado = cliente_real.get(f"{API}/control/status", headers=cabeceras(pc)).json()
    pc["control_version"] = estado["version_control"]
    producto = crear_producto(
        cliente_real, pc, categoria_id=categoria["id"], precio=500, stock=1000
    )
    ventas = []
    for _ in range(203):
        respuesta = cliente_real.post(
            f"{API}/ventas", json=_venta(producto, cantidad=1), headers=cabeceras(pc)
        )
        assert respuesta.status_code == 201, respuesta.text
        ventas.append(respuesta.json()["id"])
    with get_engine().begin() as conexion:
        conexion.execute(
            text("UPDATE motostock.ventas SET fecha = now() - interval '31 days' WHERE id = :id"),
            {"id": ventas[0]},
        )

    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")
    respuesta = cliente_real.get(f"{API}/sync/bootstrap", headers=_auth_movil(movil))
    assert respuesta.status_code == 200, respuesta.text
    recibidas = respuesta.json()["ventas_ultimos_30_dias"]
    assert {v["id"] for v in recibidas} == set(ventas[1:])
    assert all(len(v["detalles"]) == 1 and len(v["pagos"]) == 1 for v in recibidas)
    assert recibidas[0]["detalles"][0]["total_centimos"] == 500


def _auth_movil(sesion: dict[str, Any]) -> dict[str, str]:
    return {"Authorization": f"Bearer {sesion['access_token']}"}
