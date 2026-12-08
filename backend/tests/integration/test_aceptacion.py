"""Criterios de aceptación de docs/10 sin prueba propia hasta la auditoría de fase 9.

AC-05 (stock inicial 0), AC-06 (entrada multi-SKU atómica), AC-12 (precio histórico
y reconfirmación), AC-13 (rollback inducido), AC-26 (QR de un solo uso y vencido) y
AC-31 (logs sin secretos).
"""

from __future__ import annotations

import logging
import uuid
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from app.models.control import TokenVinculacion
from fastapi.testclient import TestClient
from sqlalchemy import func, select, text, update
from sqlalchemy.orm import Session

from tests.integration.apoyo import (
    PASSWORD,
    auth,
    cabeceras,
    crear_categoria,
    crear_producto,
    iniciar_sesion,
    registrar_venta,
)

API = "/api/v1"
pytestmark = pytest.mark.integration


def _kardex(cliente: TestClient, sesion: dict[str, Any], producto_id: str) -> list[Any]:
    respuesta = cliente.get(f"{API}/productos/{producto_id}/kardex", headers=auth(sesion))
    assert respuesta.status_code == 200, respuesta.text
    items: list[Any] = respuesta.json()["items"]
    return items


def _stock(cliente: TestClient, sesion: dict[str, Any], producto_id: str) -> int:
    respuesta = cliente.get(f"{API}/productos/{producto_id}", headers=auth(sesion))
    stock: int = respuesta.json()["stock_actual"]
    return stock


def test_ac05_stock_inicial_cero_no_genera_movimiento(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    categoria = crear_categoria(cliente, desktop)
    vacio = crear_producto(cliente, desktop, categoria_id=categoria["id"], nombre="A", stock=0)
    lleno = crear_producto(cliente, desktop, categoria_id=categoria["id"], nombre="B", stock=4)

    assert _kardex(cliente, desktop, vacio["id"]) == []
    movimientos = _kardex(cliente, desktop, lleno["id"])
    assert [m["tipo_operacion"] for m in movimientos] == ["STOCK_INICIAL"]
    assert movimientos[0]["stock_resultante"] == 4 == _stock(cliente, desktop, lleno["id"])


def test_ac06_entrada_multi_sku_con_linea_invalida_no_aplica_nada(
    cliente: TestClient, desktop: dict[str, Any], sesion_bd: Session
) -> None:
    categoria = crear_categoria(cliente, desktop)
    producto = crear_producto(cliente, desktop, categoria_id=categoria["id"], stock=2)
    cursor_antes = sesion_bd.scalar(text("SELECT ultimo_cursor FROM motostock.control_operativo"))

    respuesta = cliente.post(
        f"{API}/inventario/entradas",
        json={
            "id": str(uuid.uuid4()),
            "proveedor": "Proveedor",
            "productos": [
                {"producto_id": producto["id"], "cantidad": 5},
                {"producto_id": str(uuid.uuid4()), "cantidad": 1},
            ],
        },
        headers=cabeceras(desktop),
    )

    assert respuesta.status_code in {404, 409, 422}, respuesta.text
    assert _stock(cliente, desktop, producto["id"]) == 2
    assert [m["tipo_operacion"] for m in _kardex(cliente, desktop, producto["id"])] == [
        "STOCK_INICIAL"
    ]
    cursor = sesion_bd.scalar(text("SELECT ultimo_cursor FROM motostock.control_operativo"))
    assert cursor == cursor_antes


def test_ac12_precio_historico_y_reconfirmacion(
    cliente: TestClient, desktop: dict[str, Any]
) -> None:
    categoria = crear_categoria(cliente, desktop)
    producto = crear_producto(cliente, desktop, categoria_id=categoria["id"], precio=1000)
    venta = registrar_venta(cliente, desktop, producto=producto)
    assert venta.status_code == 201, venta.text

    editado = cliente.patch(
        f"{API}/productos/{producto['id']}",
        json={"version_esperada": producto["version"], "precio_venta_centimos": 1500},
        headers=cabeceras(desktop),
    )
    assert editado.status_code == 200, editado.text

    # La venta confirmada conserva el precio con que se vendió.
    historica = cliente.get(f"{API}/ventas/{venta.json()['id']}", headers=auth(desktop)).json()
    assert historica["detalles"][0]["precio_unitario_centimos"] == 1000
    # Un carrito armado con el precio/versión anterior debe reconfirmarse.
    obsoleta = registrar_venta(cliente, desktop, producto=producto)
    assert obsoleta.status_code == 409
    assert obsoleta.json()["error"]["codigo"] == "PRECIO_CAMBIADO"
    # Con el precio vigente se vende al nuevo precio; no hay override en el carrito.
    vigente = registrar_venta(cliente, desktop, producto=editado.json())
    assert vigente.status_code == 201, vigente.text
    assert vigente.json()["total_centimos"] == 1500


def test_ac13_rollback_inducido_no_deja_venta_parcial(
    cliente: TestClient,
    desktop: dict[str, Any],
    sesion_bd: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    categoria = crear_categoria(cliente, desktop)
    producto = crear_producto(cliente, desktop, categoria_id=categoria["id"], stock=3)
    cursor_antes = sesion_bd.scalar(text("SELECT ultimo_cursor FROM motostock.control_operativo"))

    import app.modules.sales.service as ventas

    original = ventas.registrar_cambio

    def fallar_al_registrar_venta(*args: Any, **kwargs: Any) -> None:
        if kwargs.get("entidad") == "venta":
            raise RuntimeError("fallo inducido en el cursor de cambios")
        original(*args, **kwargs)

    monkeypatch.setattr(ventas, "registrar_cambio", fallar_al_registrar_venta)
    clave = uuid.uuid4()
    with pytest.raises(RuntimeError, match="fallo inducido"):
        cliente.post(
            f"{API}/ventas",
            json={
                "id": str(uuid.uuid4()),
                "productos": [
                    {
                        "producto_id": producto["id"],
                        "cantidad": 2,
                        "precio_unitario_centimos": producto["precio_venta_centimos"],
                        "version_producto": producto["version"],
                    }
                ],
                "descuento_centimos": 0,
                "pagos": [
                    {"metodo": "EFECTIVO", "importe_centimos": 2000, "recibido_centimos": 2000}
                ],
            },
            headers=cabeceras(desktop, clave=clave),
        )
    monkeypatch.undo()

    for tabla in ("ventas", "pagos", "detalles_venta"):
        assert sesion_bd.scalar(text(f"SELECT count(*) FROM motostock.{tabla}")) == 0, tabla
    recibos = sesion_bd.scalar(
        text("SELECT count(*) FROM motostock.operaciones_sincronizacion WHERE id = :id"),
        {"id": clave},
    )
    assert recibos == 0
    assert _stock(cliente, desktop, producto["id"]) == 3
    cursor = sesion_bd.scalar(text("SELECT ultimo_cursor FROM motostock.control_operativo"))
    assert cursor == cursor_antes
    # Sin recibo del intento fallido: una nueva confirmación se aplica una vez.
    reintento = registrar_venta(cliente, desktop, producto=producto, cantidad=2)
    assert reintento.status_code == 201, reintento.text
    assert _stock(cliente, desktop, producto["id"]) == 1


def test_ac26_qr_un_solo_uso_y_vencido(
    cliente: TestClient,
    desktop: dict[str, Any],
    movil: dict[str, Any],
    sesion_bd: Session,
) -> None:
    def token() -> str:
        respuesta = cliente.post(f"{API}/dispositivos/vinculaciones/token", headers=auth(desktop))
        assert respuesta.status_code == 200, respuesta.text
        valor: str = respuesta.json()["token"]
        return valor

    def confirmar(valor: str) -> Any:
        return cliente.post(
            f"{API}/dispositivos/vinculaciones/confirmar",
            json={"token": valor},
            headers=auth(movil),
        )

    vencido = token()
    sesion_bd.execute(
        update(TokenVinculacion).values(expiracion=datetime.now(UTC) - timedelta(seconds=1))
    )
    sesion_bd.flush()
    rechazo = confirmar(vencido)
    assert rechazo.status_code == 409
    assert rechazo.json()["error"]["codigo"] == "TOKEN_VINCULACION_INVALIDO"

    valido = token()
    assert confirmar(valido).status_code == 200
    reuso = confirmar(valido)
    assert reuso.status_code == 409
    assert sesion_bd.scalar(select(func.count()).select_from(TokenVinculacion)) == 2


def test_ac31_logs_sin_secretos(
    cliente: TestClient, propietario: Any, caplog: pytest.LogCaptureFixture
) -> None:
    caplog.set_level(logging.DEBUG)
    fallido = cliente.post(
        f"{API}/auth/login",
        json={
            "nombre_usuario": "propietario",
            "password": "contraseña-equivocada-123",
            "dispositivo": {"tipo": "DESKTOP", "nombre": "PC"},
        },
    )
    assert fallido.status_code == 401
    sesion = iniciar_sesion(cliente)
    renovada = cliente.post(f"{API}/auth/refresh", json={"refresh_token": sesion["refresh_token"]})
    assert renovada.status_code == 200

    registro = caplog.text
    for secreto in (
        PASSWORD,
        "contraseña-equivocada-123",
        sesion["access_token"],
        sesion["refresh_token"],
        renovada.json()["access_token"],
        renovada.json()["refresh_token"],
    ):
        assert secreto not in registro
