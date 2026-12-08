"""Utilidades compartidas por las pruebas de integración."""

from __future__ import annotations

import uuid
from typing import Any

from app.core.security import hash_password
from app.models.auth import Usuario
from sqlalchemy.orm import Session

PASSWORD = "ClaveSegura123!"


def crear_usuario(
    sesion: Session, nombre: str = "propietario", password: str = PASSWORD
) -> Usuario:
    usuario = Usuario(nombre_usuario=nombre, password_hash=hash_password(password))
    sesion.add(usuario)
    sesion.flush()
    return usuario


def iniciar_sesion(
    cliente: Any,
    *,
    tipo: str = "DESKTOP",
    nombre: str = "Dispositivo de prueba",
    usuario: str = "propietario",
    password: str = PASSWORD,
    activar: bool = True,
    dispositivo_id: str | None = None,
) -> dict[str, Any]:
    """Login; si el control está sin asignar y `activar`, toma la autoridad inicial
    (ADR-0006) como haría el cliente tras su bootstrap."""
    respuesta = cliente.post(
        "/api/v1/auth/login",
        json={
            "nombre_usuario": usuario,
            "password": password,
            "dispositivo": {
                "tipo": tipo,
                "nombre": nombre,
                **({"id": dispositivo_id} if dispositivo_id else {}),
            },
        },
    )
    assert respuesta.status_code == 200, respuesta.text
    datos = respuesta.json()
    control = datos["control"]
    datos["generacion"] = control["generacion_servidor"]
    datos["control_version"] = control["version_control"]
    if activar and control["estado"] == "UNASSIGNED":
        activado = activar_inicial(cliente, datos, cursor=control["ultimo_cursor"])
        assert activado.status_code == 200, activado.text
        datos["control"] = {**control, **activado.json()}
        datos["control_version"] = activado.json()["version_control"]
    return datos


def auth(sesion: dict[str, Any]) -> dict[str, str]:
    return {"Authorization": f"Bearer {sesion['access_token']}"}


def activar_inicial(cliente: Any, sesion: dict[str, Any], *, cursor: int = 0) -> Any:
    return cliente.post(
        "/api/v1/control/activate-inicial",
        json={
            "version_control": sesion["control_version"],
            "generacion_servidor": sesion["generacion"],
            "cursor_aplicado": cursor,
        },
        headers=auth(sesion),
    )


def operacion_push(
    sesion: dict[str, Any],
    *,
    tipo: str,
    secuencia: int,
    contenido: dict[str, Any],
    version: int | None = None,
    operacion_id: str | None = None,
) -> dict[str, Any]:
    return {
        "id": operacion_id or str(uuid.uuid4()),
        "tipo": tipo,
        "secuencia_local": secuencia,
        "version_control": sesion["control_version"] if version is None else version,
        "generacion_servidor": sesion["generacion"],
        "fecha_dispositivo": "2026-12-07T10:00:00-05:00",
        "contenido": contenido,
    }


def cabeceras(
    sesion: dict[str, Any],
    *,
    clave: uuid.UUID | None = None,
    version: int | None = None,
) -> dict[str, str]:
    return {
        "Authorization": f"Bearer {sesion['access_token']}",
        "Idempotency-Key": str(clave or uuid.uuid4()),
        "X-Control-Version": str(sesion["control_version"] if version is None else version),
        "X-Generacion-Servidor": str(sesion["generacion"]),
    }


def crear_categoria(
    cliente: Any, sesion: dict[str, Any], nombre: str = "Repuestos"
) -> dict[str, Any]:
    respuesta = cliente.post(
        "/api/v1/categorias",
        json={"id": str(uuid.uuid4()), "nombre": nombre},
        headers=cabeceras(sesion),
    )
    assert respuesta.status_code == 201, respuesta.text
    return respuesta.json()


def crear_producto(
    cliente: Any,
    sesion: dict[str, Any],
    *,
    categoria_id: str,
    nombre: str = "Bujía",
    precio: int = 1000,
    stock: int = 10,
    stock_minimo: int | None = None,
) -> dict[str, Any]:
    cuerpo: dict[str, Any] = {
        "id": str(uuid.uuid4()),
        "categoria_id": categoria_id,
        "nombre": nombre,
        "precio_venta_centimos": precio,
        "stock_inicial": stock,
    }
    if stock_minimo is not None:
        cuerpo["stock_minimo"] = stock_minimo
    respuesta = cliente.post("/api/v1/productos", json=cuerpo, headers=cabeceras(sesion))
    assert respuesta.status_code == 201, respuesta.text
    return respuesta.json()


def registrar_venta(
    cliente: Any,
    sesion: dict[str, Any],
    *,
    producto: dict[str, Any],
    cantidad: int = 1,
    descuento: int = 0,
    pagos: list[dict[str, Any]] | None = None,
    fecha: str | None = None,
) -> Any:
    total = producto["precio_venta_centimos"] * cantidad - descuento
    if pagos is None:
        pagos = [
            {
                "metodo": "EFECTIVO",
                "importe_centimos": total,
                "recibido_centimos": total,
            }
        ]
    cuerpo: dict[str, Any] = {
        "id": str(uuid.uuid4()),
        "productos": [
            {
                "producto_id": producto["id"],
                "cantidad": cantidad,
                "precio_unitario_centimos": producto["precio_venta_centimos"],
                "version_producto": producto["version"],
            }
        ],
        "descuento_centimos": descuento,
        "pagos": pagos,
    }
    if fecha is not None:
        cuerpo["fecha"] = fecha
    return cliente.post("/api/v1/ventas", json=cuerpo, headers=cabeceras(sesion))
