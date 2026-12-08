"""Regresiones del bloque 7 de la auditoría: ADR-0002, 0003 B, 0004 y 0006."""

from __future__ import annotations

import uuid
from typing import Any

import pytest
from app.models.control import ControlOperativo
from app.models.sync import OperacionSincronizacion
from fastapi.testclient import TestClient
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from tests.integration.apoyo import (
    activar_inicial,
    auth,
    cabeceras,
    crear_categoria,
    crear_producto,
    iniciar_sesion,
    operacion_push,
)

API = "/api/v1"
pytestmark = pytest.mark.integration


def _push(cliente: TestClient, sesion: dict[str, Any], *ops: dict[str, Any]) -> list[Any]:
    respuesta = cliente.post(
        f"{API}/sync/push", json={"operaciones": list(ops)}, headers=auth(sesion)
    )
    assert respuesta.status_code == 200, respuesta.text
    return list(respuesta.json()["resultados"])


def _venta(producto: dict[str, Any], cantidad: int) -> dict[str, Any]:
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
        "pagos": [{"metodo": "EFECTIVO", "importe_centimos": total, "recibido_centimos": total}],
    }


def _estado(cliente: TestClient, sesion: dict[str, Any]) -> dict[str, Any]:
    respuesta = cliente.get(f"{API}/control/status", headers=auth(sesion))
    assert respuesta.status_code == 200, respuesta.text
    return dict(respuesta.json())


def _stock(cliente: TestClient, sesion: dict[str, Any], producto: dict[str, Any]) -> int:
    datos = cliente.get(f"{API}/productos/{producto['id']}", headers=auth(sesion)).json()
    return int(datos["stock_actual"])


def _recibos(sesion_bd: Session, operacion_id: str) -> int:
    return int(
        sesion_bd.scalar(
            select(func.count())
            .select_from(OperacionSincronizacion)
            .where(OperacionSincronizacion.id == uuid.UUID(operacion_id))
        )
        or 0
    )


# --- ADR-0006: autoridad inicial explícita -------------------------------------------


def test_login_no_asigna_autoridad(cliente: TestClient, propietario: object) -> None:
    for tipo in ("MOBILE", "DESKTOP"):
        sesion = iniciar_sesion(cliente, tipo=tipo, nombre=tipo, activar=False)
        assert sesion["control"]["estado"] == "UNASSIGNED"
        escritura = cliente.post(
            f"{API}/categorias",
            json={"id": str(uuid.uuid4()), "nombre": f"Sin activar {tipo}"},
            headers=cabeceras(sesion),
        )
        assert escritura.status_code == 409, escritura.text
        assert escritura.json()["error"]["codigo"] == "SIN_AUTORIDAD"
    assert _estado(cliente, sesion)["estado"] == "UNASSIGNED"


def test_push_movil_sin_activar_no_consume_secuencia(
    cliente: TestClient, propietario: object, sesion_bd: Session
) -> None:
    movil = iniciar_sesion(cliente, tipo="MOBILE", activar=False)
    op = operacion_push(
        movil,
        tipo="CREAR_CATEGORIA",
        secuencia=1,
        contenido={"id": str(uuid.uuid4()), "nombre": "Antes de activar"},
    )
    resultado = _push(cliente, movil, op)[0]
    assert resultado["estado"] == "NO_PROCESADA"
    assert resultado["error"]["codigo"] == "SIN_AUTORIDAD"
    assert _recibos(sesion_bd, op["id"]) == 0


def test_activacion_inicial_movil_exige_bootstrap_y_es_idempotente(
    cliente: TestClient, propietario: object, sesion_bd: Session
) -> None:
    pc = iniciar_sesion(cliente)
    crear_categoria(cliente, pc)
    # Simula un servidor sin autoridad pero con historial (p. ej. tras reasignar).
    control = sesion_bd.get(ControlOperativo, 1)
    assert control is not None
    control.estado = "UNASSIGNED"
    control.dispositivo_autorizado_id = None
    sesion_bd.flush()
    movil = iniciar_sesion(cliente, tipo="MOBILE", activar=False)
    assert movil["control"]["ultimo_cursor"] > 0

    viejo = activar_inicial(cliente, movil, cursor=0)
    assert viejo.status_code == 409, viejo.text
    assert viejo.json()["error"]["codigo"] == "CURSOR_INSUFICIENTE"

    cursor = movil["control"]["ultimo_cursor"]
    primera = activar_inicial(cliente, movil, cursor=cursor)
    assert primera.status_code == 200, primera.text
    assert primera.json()["estado"] == "MOBILE_ACTIVE"
    # Respuesta perdida: repetir con el mismo cuerpo devuelve el mismo estado.
    repetida = activar_inicial(cliente, movil, cursor=cursor)
    assert repetida.status_code == 200, repetida.text
    assert repetida.json() == primera.json()

    pc["control_version"] = control.version_control
    ajena = activar_inicial(cliente, pc)
    assert ajena.status_code == 409
    assert ajena.json()["error"]["codigo"] == "CONTROL_YA_ASIGNADO"


# --- ADR-0004: generación del servidor ------------------------------------------------


def test_generacion_distinta_con_misma_epoca_se_rechaza(
    cliente: TestClient, propietario: object
) -> None:
    pc = iniciar_sesion(cliente)
    falsa = {**pc, "generacion": str(uuid.uuid4())}
    respuesta = cliente.post(
        f"{API}/categorias",
        json={"id": str(uuid.uuid4()), "nombre": "Generación vieja"},
        headers=cabeceras(falsa),
    )
    assert respuesta.status_code == 409, respuesta.text
    assert respuesta.json()["error"]["codigo"] == "GENERACION_OBSOLETA"
    sin_cabecera = cabeceras(pc)
    del sin_cabecera["X-Generacion-Servidor"]
    faltante = cliente.post(
        f"{API}/categorias",
        json={"id": str(uuid.uuid4()), "nombre": "Sin generación"},
        headers=sin_cabecera,
    )
    assert faltante.status_code == 422
    assert faltante.json()["error"]["codigo"] == "FALTA_GENERACION_SERVIDOR"
    categorias = cliente.get(f"{API}/categorias", headers=auth(pc)).json()
    assert categorias["items"] == []


def test_push_con_generacion_obsoleta_no_consume_secuencia_y_reenvio_devuelve_recibo(
    cliente: TestClient, propietario: object, sesion_bd: Session
) -> None:
    movil = iniciar_sesion(cliente, tipo="MOBILE")
    contenido = {"id": str(uuid.uuid4()), "nombre": "Offline"}
    vieja = {**movil, "generacion": str(uuid.uuid4())}
    op_vieja = operacion_push(vieja, tipo="CREAR_CATEGORIA", secuencia=1, contenido=contenido)
    rechazo = _push(cliente, movil, op_vieja)[0]
    assert rechazo["estado"] == "NO_PROCESADA"
    assert rechazo["error"]["codigo"] == "GENERACION_OBSOLETA"
    assert _recibos(sesion_bd, op_vieja["id"]) == 0

    # La misma secuencia sigue disponible con la generación vigente.
    op = operacion_push(movil, tipo="CREAR_CATEGORIA", secuencia=1, contenido=contenido)
    assert _push(cliente, movil, op)[0]["estado"] == "PROCESADA"
    # Un reenvío de una operación ya aceptada devuelve su recibo aunque la generación
    # que trae no sea la vigente: el recibo se consulta antes del fencing.
    reenvio = {**op, "generacion_servidor": str(uuid.uuid4())}
    assert _push(cliente, movil, reenvio)[0]["estado"] == "PROCESADA"


def test_cli_nueva_generacion_revoca_sesiones(cliente_real: TestClient) -> None:
    from app.cli import nueva_generacion

    pc = iniciar_sesion(cliente_real)
    with pytest.raises(SystemExit):
        nueva_generacion("restauración de prueba", confirmar=False)
    assert cliente_real.get(f"{API}/auth/me", headers=auth(pc)).status_code == 200
    nueva_generacion("restauración de prueba", confirmar=True)
    assert cliente_real.get(f"{API}/auth/me", headers=auth(pc)).status_code == 401
    otra = iniciar_sesion(cliente_real, activar=False, dispositivo_id=pc["dispositivo"]["id"])
    assert otra["generacion"] != pc["generacion"]
    assert otra["control"]["estado"] == "UNASSIGNED"
    assert otra["control"]["version_control"] == pc["control_version"] + 1


# --- ADR-0003 B: cancelación de transferencias ---------------------------------------


def _solicitar(
    cliente: TestClient, quien: dict[str, Any], destino: dict[str, Any]
) -> dict[str, Any]:
    estado = _estado(cliente, quien)
    respuesta = cliente.post(
        f"{API}/control/request",
        json={
            "transferencia_id": str(uuid.uuid4()),
            "destino_id": destino["dispositivo"]["id"],
            "version_esperada": estado["version_control"],
            "generacion_servidor": quien["generacion"],
        },
        headers=auth(quien),
    )
    assert respuesta.status_code == 200, respuesta.text
    return dict(respuesta.json())


def _cancelar(cliente: TestClient, quien: dict[str, Any], estado: dict[str, Any]) -> Any:
    return cliente.post(
        f"{API}/control/cancel",
        json={
            "transferencia_id": estado["transferencia"]["transferencia_id"],
            "version_control": estado["version_control"],
            "generacion_servidor": quien["generacion"],
            "motivo": "El destino no respondió",
        },
        headers=auth(quien),
    )


def test_pc_cancela_transferencia_preparando_destino(
    cliente: TestClient, propietario: object
) -> None:
    pc = iniciar_sesion(cliente)
    movil = iniciar_sesion(cliente, tipo="MOBILE")
    transferencia = _solicitar(cliente, pc, movil)
    assert transferencia["transferencia"]["etapa"] == "PREPARANDO_DESTINO"

    ajena = _cancelar(cliente, movil, transferencia)
    assert ajena.status_code == 403

    cancelada = _cancelar(cliente, pc, transferencia)
    assert cancelada.status_code == 200, cancelada.text
    estado = cancelada.json()
    assert estado["estado"] == "DESKTOP_ACTIVE"
    assert estado["transferencia"]["etapa"] == "CANCELADA"
    assert estado["version_control"] == transferencia["version_control"] + 1
    assert _cancelar(cliente, pc, transferencia).json() == estado

    tardio = cliente.post(
        f"{API}/control/activate",
        json={
            "transferencia_id": transferencia["transferencia"]["transferencia_id"],
            "version_control": transferencia["version_control"],
            "generacion_servidor": movil["generacion"],
            "cursor_aplicado": estado["ultimo_cursor"],
        },
        headers=auth(movil),
    )
    assert tardio.status_code == 409
    pc["control_version"] = estado["version_control"]
    crear_categoria(cliente, pc, "Tras cancelar")


def test_movil_cancela_drenaje_y_conserva_autoridad(
    cliente: TestClient, propietario: object
) -> None:
    movil = iniciar_sesion(cliente, tipo="MOBILE")
    pc = iniciar_sesion(cliente)
    transferencia = _solicitar(cliente, movil, pc)
    assert transferencia["transferencia"]["etapa"] == "DRENANDO_MOVIL"
    cancelada = _cancelar(cliente, movil, transferencia)
    assert cancelada.status_code == 200, cancelada.text
    assert cancelada.json()["estado"] == "MOBILE_ACTIVE"
    movil["control_version"] = cancelada.json()["version_control"]
    crear_categoria(cliente, movil, "Tras cancelar drenaje")


def test_no_se_cancela_con_origen_liberado(cliente: TestClient, propietario: object) -> None:
    pc = iniciar_sesion(cliente)
    movil = iniciar_sesion(cliente, tipo="MOBILE")
    transferencia = _solicitar(cliente, pc, movil)
    liberada = cliente.post(
        f"{API}/control/release",
        json={
            "transferencia_id": transferencia["transferencia"]["transferencia_id"],
            "version_control": transferencia["version_control"],
            "generacion_servidor": pc["generacion"],
            "sin_pendientes": True,
        },
        headers=auth(pc),
    )
    assert liberada.status_code == 200, liberada.text
    rechazo = _cancelar(cliente, pc, transferencia)
    assert rechazo.status_code == 409
    assert rechazo.json()["error"]["codigo"] == "CANCELACION_NO_SEGURA"


def test_cli_reasigna_transferencia_atascada(cliente_real: TestClient) -> None:
    """H-14: PC liberó, el móvil nunca activó; el admin devuelve la autoridad."""
    from app.cli import reasignar_control

    pc = iniciar_sesion(cliente_real)
    movil = iniciar_sesion(cliente_real, tipo="MOBILE")
    transferencia = _solicitar(cliente_real, pc, movil)
    liberada = cliente_real.post(
        f"{API}/control/release",
        json={
            "transferencia_id": transferencia["transferencia"]["transferencia_id"],
            "version_control": transferencia["version_control"],
            "generacion_servidor": pc["generacion"],
            "sin_pendientes": True,
        },
        headers=auth(pc),
    )
    assert liberada.status_code == 200, liberada.text
    with pytest.raises(SystemExit):
        reasignar_control(pc["dispositivo"]["id"], "móvil perdido", confirmar=False)
    assert _estado(cliente_real, pc)["estado"] == "TRANSFERRING"

    reasignar_control(pc["dispositivo"]["id"], "móvil perdido", confirmar=True)
    estado = _estado(cliente_real, pc)
    assert estado["estado"] == "DESKTOP_ACTIVE"
    assert estado["dispositivo_autorizado_id"] == pc["dispositivo"]["id"]
    tardio = cliente_real.post(
        f"{API}/control/activate",
        json={
            "transferencia_id": transferencia["transferencia"]["transferencia_id"],
            "version_control": transferencia["version_control"],
            "generacion_servidor": movil["generacion"],
            "cursor_aplicado": estado["ultimo_cursor"],
        },
        headers=auth(movil),
    )
    assert tardio.status_code == 409
    pc["control_version"] = estado["version_control"]
    crear_categoria(cliente_real, pc, "Tras reasignar")


# --- ADR-0002: resolución por tipo ----------------------------------------------------


def _resolver(
    cliente: TestClient,
    sesion: dict[str, Any],
    conflicto_id: str,
    accion: str,
    datos: dict[str, Any] | None = None,
    *,
    id_resolucion: str | None = None,
) -> Any:
    return cliente.post(
        f"{API}/sync/conflicts/{conflicto_id}/resolve",
        json={
            "id_resolucion": id_resolucion or str(uuid.uuid4()),
            "motivo": "Revisión del propietario",
            "accion": accion,
            "datos": datos or {},
        },
        headers=auth(sesion),
    )


def _movil_con_venta_en_conflicto(
    cliente: TestClient,
) -> tuple[dict[str, Any], dict[str, Any], dict[str, Any]]:
    movil = iniciar_sesion(cliente, tipo="MOBILE")
    categoria = crear_categoria(cliente, movil)
    producto = crear_producto(cliente, movil, categoria_id=categoria["id"], precio=1000, stock=1)
    op = operacion_push(
        movil, tipo="REGISTRAR_VENTA", secuencia=1, contenido=_venta(producto, cantidad=3)
    )
    resultado = _push(cliente, movil, op)[0]
    assert resultado["estado"] == "CONFLICTO"
    assert resultado["error"]["codigo"] == "STOCK_INSUFICIENTE"
    return movil, producto, op


def test_venta_en_conflicto_por_stock_se_reconcilia_tras_corregir_stock(
    cliente: TestClient, propietario: object
) -> None:
    movil, producto, op = _movil_con_venta_en_conflicto(cliente)

    con_cambios = _resolver(
        cliente, movil, op["id"], "REGISTRAR_RECONCILIADA", {"contenido": op["contenido"]}
    )
    assert con_cambios.status_code == 422

    sin_stock = _resolver(cliente, movil, op["id"], "REGISTRAR_RECONCILIADA")
    assert sin_stock.status_code == 409, sin_stock.text
    assert sin_stock.json()["error"]["codigo"] == "STOCK_INSUFICIENTE"
    assert _stock(cliente, movil, producto) == 1

    # El propietario corrige el stock con una entrada justificada (no autoajuste).
    entrada = cliente.post(
        f"{API}/inventario/entradas",
        json={
            "id": str(uuid.uuid4()),
            "motivo": "Conteo: llegaron 2 sin registrar",
            "productos": [{"producto_id": producto["id"], "cantidad": 2}],
        },
        headers=cabeceras(movil),
    )
    assert entrada.status_code == 201, entrada.text

    id_resolucion = str(uuid.uuid4())
    resuelta = _resolver(
        cliente, movil, op["id"], "REGISTRAR_RECONCILIADA", id_resolucion=id_resolucion
    )
    assert resuelta.status_code == 200, resuelta.text
    cuerpo = resuelta.json()
    assert cuerpo["estado"] == "PROCESADA"
    assert cuerpo["resultado"]["id"] == op["contenido"]["id"]
    assert _stock(cliente, movil, producto) == 0

    # Reintento de la resolución (respuesta perdida): mismo resultado, sin doble efecto.
    otra_vez = _resolver(
        cliente, movil, op["id"], "REGISTRAR_RECONCILIADA", id_resolucion=id_resolucion
    )
    assert otra_vez.status_code == 200
    assert otra_vez.json()["resultado"] == cuerpo["resultado"]
    assert _stock(cliente, movil, producto) == 0
    ventas = cliente.get(f"{API}/ventas", headers=auth(movil)).json()["items"]
    assert [v["id"] for v in ventas].count(op["contenido"]["id"]) == 1

    # El reenvío del original devuelve el recibo reconciliado y la cola avanza.
    assert _push(cliente, movil, op)[0]["estado"] == "PROCESADA"
    siguiente = operacion_push(
        movil,
        tipo="CREAR_CATEGORIA",
        secuencia=2,
        contenido={"id": str(uuid.uuid4()), "nombre": "Después"},
    )
    assert _push(cliente, movil, siguiente)[0]["estado"] == "PROCESADA"


def test_declarar_venta_no_ocurrida_exige_confirmacion(
    cliente: TestClient, propietario: object
) -> None:
    movil, producto, op = _movil_con_venta_en_conflicto(cliente)
    sin_confirmar = _resolver(cliente, movil, op["id"], "DECLARAR_NO_OCURRIDA")
    assert sin_confirmar.status_code == 422
    assert sin_confirmar.json()["error"]["codigo"] == "CONFIRMACION_REQUERIDA"

    declarada = _resolver(
        cliente,
        movil,
        op["id"],
        "DECLARAR_NO_OCURRIDA",
        {"confirmar_sin_efecto_fisico": True},
    )
    assert declarada.status_code == 200, declarada.text
    assert declarada.json()["resultado"] == {"resolucion": "NO_OCURRIDA"}
    assert _stock(cliente, movil, producto) == 1
    assert _push(cliente, movil, op)[0]["estado"] == "PROCESADA"
    auditoria = cliente.get(
        f"{API}/auditoria", params={"entidad": "operacion_sincronizacion"}, headers=auth(movil)
    )
    assert auditoria.status_code == 200, auditoria.text
    registro = auditoria.json()["items"][0]
    assert registro["valor_anterior"]["contenido"]["id"] == op["contenido"]["id"]


def test_categoria_en_conflicto_se_registra_con_contenido_corregido(
    cliente: TestClient, propietario: object
) -> None:
    movil = iniciar_sesion(cliente, tipo="MOBILE")
    crear_categoria(cliente, movil, "Frenos")
    op = operacion_push(
        movil,
        tipo="CREAR_CATEGORIA",
        secuencia=1,
        contenido={"id": str(uuid.uuid4()), "nombre": "Frenos"},
    )
    assert _push(cliente, movil, op)[0]["estado"] == "CONFLICTO"
    corregido = {**op["contenido"], "nombre": "Frenos traseros"}
    resuelta = _resolver(
        cliente, movil, op["id"], "REGISTRAR_RECONCILIADA", {"contenido": corregido}
    )
    assert resuelta.status_code == 200, resuelta.text
    nombres = {
        c["nombre"] for c in cliente.get(f"{API}/categorias", headers=auth(movil)).json()["items"]
    }
    assert nombres == {"Frenos", "Frenos traseros"}


def test_pc_no_resuelve_conflictos_del_movil(cliente: TestClient, propietario: object) -> None:
    movil, _, op = _movil_con_venta_en_conflicto(cliente)
    pc = iniciar_sesion(cliente)
    intento = _resolver(
        cliente, pc, op["id"], "DECLARAR_NO_OCURRIDA", {"confirmar_sin_efecto_fisico": True}
    )
    assert intento.status_code == 404
