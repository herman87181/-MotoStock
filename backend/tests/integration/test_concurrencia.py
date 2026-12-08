"""Pruebas de concurrencia con conexiones y transacciones reales de PostgreSQL.

A diferencia del resto de la integración, aquí no hay savepoint compartido:
cada petición usa su propia conexión del pool y hace COMMIT, igual que en
producción. El esquema se recrea al terminar cada prueba.
"""

from __future__ import annotations

import threading
import uuid
from collections import Counter
from collections.abc import Callable
from concurrent.futures import ThreadPoolExecutor
from functools import partial
from typing import Any

import httpx2
import pytest
from app.core.db import get_engine
from fastapi.testclient import TestClient
from sqlalchemy import text

from tests.integration.apoyo import (
    PASSWORD,
    cabeceras,
    crear_categoria,
    crear_producto,
    iniciar_sesion,
)

API = "/api/v1"
pytestmark = pytest.mark.integration


def en_paralelo(tareas: list[Callable[[], httpx2.Response]]) -> list[httpx2.Response]:
    """Lanza las tareas a la vez (barrera) y devuelve las respuestas en orden."""
    barrera = threading.Barrier(len(tareas))

    def ejecutar(tarea: Callable[[], httpx2.Response]) -> httpx2.Response:
        barrera.wait(timeout=10)
        return tarea()

    with ThreadPoolExecutor(max_workers=len(tareas)) as ejecutor:
        return list(ejecutor.map(ejecutar, tareas))


def escalar(sql: str, **parametros: Any) -> Any:
    with get_engine().connect() as conexion:
        return conexion.execute(text(sql), parametros).scalar_one()


def preparar_pc(cliente: TestClient, *, stock: int = 5, precio: int = 1000) -> tuple:
    """Inicia sesión en la PC, le asigna la autoridad y crea un producto."""
    pc = iniciar_sesion(cliente)
    categoria = crear_categoria(cliente, pc)
    estado = cliente.get(f"{API}/control/status", headers=cabeceras(pc)).json()
    pc["control_version"] = estado["version_control"]
    producto = crear_producto(cliente, pc, categoria_id=categoria["id"], precio=precio, stock=stock)
    return pc, producto


def cuerpo_venta(producto: dict[str, Any], cantidad: int = 1) -> dict[str, Any]:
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


def test_ventas_simultaneas_no_sobrevenden(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=5)

    respuestas = en_paralelo(
        [
            lambda: cliente_real.post(
                f"{API}/ventas", json=cuerpo_venta(producto), headers=cabeceras(pc)
            )
            for _ in range(12)
        ]
    )

    codigos = Counter(r.status_code for r in respuestas)
    assert codigos == {201: 5, 409: 7}, [r.text for r in respuestas if r.status_code >= 500]
    assert (
        escalar("SELECT stock_actual FROM motostock.productos WHERE id = :id", id=producto["id"])
        == 0
    )
    assert escalar("SELECT count(*) FROM motostock.ventas") == 5
    assert (
        escalar(
            "SELECT count(*) FROM motostock.movimientos_inventario m "
            "JOIN motostock.operaciones_inventario o ON o.id = m.operacion_id "
            "WHERE o.tipo = 'VENTA'"
        )
        == 5
    )
    # Cada venta partió de un stock distinto (5, 4, 3, 2, 1): ningún par de
    # transacciones leyó el mismo stock. creado_en es la hora de inicio de la
    # transacción y no sirve para ordenar por commit.
    with get_engine().connect() as conexion:
        filas = conexion.execute(
            text(
                "SELECT m.stock_anterior, m.cantidad, m.stock_resultante "
                "FROM motostock.movimientos_inventario m "
                "JOIN motostock.operaciones_inventario o ON o.id = m.operacion_id "
                "WHERE o.tipo = 'VENTA' AND m.producto_id = :id"
            ),
            {"id": producto["id"]},
        ).all()
    assert sorted(f.stock_anterior for f in filas) == [1, 2, 3, 4, 5]
    assert all(f.stock_anterior + f.cantidad == f.stock_resultante for f in filas)


def test_misma_clave_simultanea_produce_un_solo_efecto(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=10)
    clave = uuid.uuid4()
    cuerpo = cuerpo_venta(producto, cantidad=2)

    respuestas = en_paralelo(
        [
            lambda: cliente_real.post(
                f"{API}/ventas", json=cuerpo, headers=cabeceras(pc, clave=clave)
            )
            for _ in range(8)
        ]
    )

    assert all(r.status_code in (200, 201) for r in respuestas), [r.text for r in respuestas]
    assert {r.json()["id"] for r in respuestas} == {cuerpo["id"]}
    assert escalar("SELECT count(*) FROM motostock.ventas") == 1
    assert (
        escalar("SELECT stock_actual FROM motostock.productos WHERE id = :id", id=producto["id"])
        == 8
    )
    assert (
        escalar(
            "SELECT count(*) FROM motostock.operaciones_sincronizacion WHERE id = :id",
            id=str(clave),
        )
        == 1
    )


def test_misma_clave_con_contenido_distinto_se_rechaza(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=10)
    clave = uuid.uuid4()
    cuerpos = [cuerpo_venta(producto, cantidad=1), cuerpo_venta(producto, cantidad=2)]

    respuestas = en_paralelo(
        [
            partial(
                cliente_real.post,
                f"{API}/ventas",
                json=cuerpo,
                headers=cabeceras(pc, clave=clave),
            )
            for cuerpo in cuerpos
        ]
    )

    codigos = sorted(r.status_code for r in respuestas)
    assert codigos == [201, 409], [r.text for r in respuestas]
    rechazo = next(r for r in respuestas if r.status_code == 409)
    assert rechazo.json()["error"]["codigo"] == "IDEMPOTENCIA_CONFLICTO"
    assert escalar("SELECT count(*) FROM motostock.ventas") == 1


def test_devoluciones_simultaneas_respetan_lo_vendido(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=5, precio=1000)
    venta = cliente_real.post(
        f"{API}/ventas", json=cuerpo_venta(producto, cantidad=3), headers=cabeceras(pc)
    )
    assert venta.status_code == 201, venta.text
    detalle = venta.json()["detalles"][0]

    def devolver() -> httpx2.Response:
        return cliente_real.post(
            f"{API}/ventas/{venta.json()['id']}/devoluciones",
            json={
                "id": str(uuid.uuid4()),
                "motivo": "Devolución concurrente",
                "detalles": [
                    {"detalle_venta_id": detalle["id"], "cantidad": 1, "reingresa_stock": True}
                ],
                "reembolsos": [{"metodo": "EFECTIVO", "importe_centimos": 1000}],
            },
            headers=cabeceras(pc),
        )

    respuestas = en_paralelo([devolver for _ in range(7)])

    codigos = Counter(r.status_code for r in respuestas)
    assert codigos == {201: 3, 409: 4}, [r.text for r in respuestas if r.status_code >= 500]
    assert escalar("SELECT coalesce(sum(importe), 0) * 100 FROM motostock.reembolsos") == 3000
    assert (
        escalar("SELECT stock_actual FROM motostock.productos WHERE id = :id", id=producto["id"])
        == 5
    )
    assert (
        escalar("SELECT estado FROM motostock.ventas WHERE id = :id", id=venta.json()["id"])
        == "DEVUELTA_TOTAL"
    )


def test_cursor_de_cambios_es_continuo_bajo_concurrencia(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=50)

    en_paralelo(
        [
            lambda: cliente_real.post(
                f"{API}/ventas", json=cuerpo_venta(producto), headers=cabeceras(pc)
            )
            for _ in range(10)
        ]
    )

    total, minimo, maximo = (
        escalar("SELECT count(*) FROM motostock.cambios_sincronizacion"),
        escalar("SELECT min(id) FROM motostock.cambios_sincronizacion"),
        escalar("SELECT max(id) FROM motostock.cambios_sincronizacion"),
    )
    assert (minimo, maximo) == (1, total), "el cursor no debe tener huecos"
    assert escalar("SELECT ultimo_cursor FROM motostock.control_operativo") == maximo


def test_venta_y_transferencia_simultaneas_respetan_el_fencing(
    cliente_real: TestClient,
) -> None:
    pc, producto = preparar_pc(cliente_real, stock=20)
    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")
    version = pc["control_version"]

    def transferir() -> httpx2.Response:
        return cliente_real.post(
            f"{API}/control/request",
            json={
                "transferencia_id": str(uuid.uuid4()),
                "destino_id": movil["dispositivo"]["id"],
                "version_esperada": version,
                "generacion_servidor": pc["generacion"],
            },
            headers=cabeceras(pc),
        )

    def vender() -> httpx2.Response:
        return cliente_real.post(
            f"{API}/ventas", json=cuerpo_venta(producto), headers=cabeceras(pc)
        )

    respuestas = en_paralelo([transferir] + [vender for _ in range(6)])

    assert respuestas[0].status_code == 200, respuestas[0].text
    ventas = respuestas[1:]
    assert all(r.status_code in (201, 409) for r in ventas), [r.text for r in ventas]
    rechazadas = {r.json()["error"]["codigo"] for r in ventas if r.status_code == 409}
    assert rechazadas <= {"TRANSFERENCIA_EN_CURSO", "CONTROL_VERSION_OBSOLETA"}
    # Ninguna venta se confirmó con una versión de control posterior al inicio
    # de la transferencia.
    assert (
        escalar(
            "SELECT count(*) FROM motostock.operaciones_sincronizacion "
            "WHERE tipo_operacion = 'VENTA' AND version_control <> :v",
            v=version,
        )
        == 0
    )
    exitosas = sum(r.status_code == 201 for r in ventas)
    assert escalar("SELECT count(*) FROM motostock.ventas") == exitosas


def test_transferencias_simultaneas_solo_una_gana(cliente_real: TestClient) -> None:
    pc, _ = preparar_pc(cliente_real)
    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")

    respuestas = en_paralelo(
        [
            lambda: cliente_real.post(
                f"{API}/control/request",
                json={
                    "transferencia_id": str(uuid.uuid4()),
                    "destino_id": movil["dispositivo"]["id"],
                    "version_esperada": pc["control_version"],
                    "generacion_servidor": pc["generacion"],
                },
                headers=cabeceras(pc),
            )
            for _ in range(4)
        ]
    )

    assert sorted(r.status_code for r in respuestas) == [200, 409, 409, 409], [
        r.text for r in respuestas
    ]


def test_refresh_simultaneo_rota_una_sola_vez(cliente_real: TestClient) -> None:
    pc = iniciar_sesion(cliente_real)
    token = pc["refresh_token"]

    respuestas = en_paralelo(
        [
            lambda: cliente_real.post(f"{API}/auth/refresh", json={"refresh_token": token})
            for _ in range(6)
        ]
    )

    exitosas = [r for r in respuestas if r.status_code == 200]
    assert len(exitosas) == 1, [r.status_code for r in respuestas]
    assert all(r.status_code == 401 for r in respuestas if r.status_code != 200)
    # Todas las sesiones de la familia nacen de un único refresh token.
    vigentes = escalar("SELECT count(*) FROM motostock.sesiones WHERE revocado_en IS NULL")
    assert vigentes <= 1


def test_primer_login_simultaneo_de_dos_pc(cliente_real: TestClient) -> None:
    respuestas = en_paralelo(
        [
            partial(
                cliente_real.post,
                f"{API}/auth/login",
                json={
                    "nombre_usuario": "propietario",
                    "password": PASSWORD,
                    "dispositivo": {"tipo": "DESKTOP", "nombre": nombre},
                },
            )
            for nombre in ("PC caja", "PC almacén")
        ]
    )

    assert all(r.status_code < 500 for r in respuestas), [r.text for r in respuestas]
    assert sorted(r.status_code for r in respuestas) == [200, 409]
    assert escalar("SELECT count(*) FROM motostock.dispositivos WHERE tipo = 'DESKTOP'") == 1


def test_confirmacion_simultanea_del_mismo_codigo_de_vinculo(
    cliente_real: TestClient,
) -> None:
    pc = iniciar_sesion(cliente_real)
    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")
    token = cliente_real.post(
        f"{API}/dispositivos/vinculaciones/token", headers=cabeceras(pc)
    ).json()["token"]

    respuestas = en_paralelo(
        [
            lambda: cliente_real.post(
                f"{API}/dispositivos/vinculaciones/confirmar",
                json={"token": token},
                headers=cabeceras(movil),
            )
            for _ in range(4)
        ]
    )

    assert all(r.status_code < 500 for r in respuestas), [r.text for r in respuestas]
    assert sorted(r.status_code for r in respuestas) == [200, 409, 409, 409]
    assert escalar("SELECT count(*) FROM motostock.vinculaciones") == 1


def test_transferencia_completa_persiste_entre_peticiones(cliente_real: TestClient) -> None:
    """Regresión: request/release/activate no hacían COMMIT y se perdían."""
    pc, _ = preparar_pc(cliente_real)
    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")

    def estado() -> dict[str, Any]:
        respuesta = cliente_real.get(f"{API}/control/status", headers=cabeceras(pc))
        assert respuesta.status_code == 200, respuesta.text
        return dict(respuesta.json())

    # PC → móvil
    ida = str(uuid.uuid4())
    respuesta = cliente_real.post(
        f"{API}/control/request",
        json={
            "transferencia_id": ida,
            "destino_id": movil["dispositivo"]["id"],
            "version_esperada": estado()["version_control"],
            "generacion_servidor": pc["generacion"],
        },
        headers=cabeceras(pc),
    )
    assert respuesta.status_code == 200, respuesta.text
    assert estado()["estado"] == "TRANSFERRING"
    actual = estado()
    respuesta = cliente_real.post(
        f"{API}/control/activate",
        json={
            "transferencia_id": ida,
            "version_control": actual["version_control"],
            "generacion_servidor": movil["generacion"],
            "cursor_aplicado": actual["ultimo_cursor"],
        },
        headers=cabeceras(movil),
    )
    assert respuesta.status_code == 200, respuesta.text
    assert estado()["estado"] == "MOBILE_ACTIVE"
    assert estado()["dispositivo_autorizado_id"] == movil["dispositivo"]["id"]

    # Móvil → PC
    vuelta = str(uuid.uuid4())
    respuesta = cliente_real.post(
        f"{API}/control/request",
        json={
            "transferencia_id": vuelta,
            "destino_id": pc["dispositivo"]["id"],
            "version_esperada": estado()["version_control"],
            "generacion_servidor": pc["generacion"],
        },
        headers=cabeceras(pc),
    )
    assert respuesta.status_code == 200, respuesta.text
    respuesta = cliente_real.post(
        f"{API}/control/release",
        json={
            "transferencia_id": vuelta,
            "version_control": estado()["version_control"],
            "generacion_servidor": movil["generacion"],
            "secuencia_final": 0,
            "sin_pendientes": True,
        },
        headers=cabeceras(movil),
    )
    assert respuesta.status_code == 200, respuesta.text
    assert estado()["transferencia"]["etapa"] == "ORIGEN_LIBERADO"
    actual = estado()
    respuesta = cliente_real.post(
        f"{API}/control/activate",
        json={
            "transferencia_id": vuelta,
            "version_control": actual["version_control"],
            "generacion_servidor": pc["generacion"],
            "cursor_aplicado": actual["ultimo_cursor"],
        },
        headers=cabeceras(pc),
    )
    assert respuesta.status_code == 200, respuesta.text
    final = estado()
    assert final["estado"] == "DESKTOP_ACTIVE"
    assert final["dispositivo_autorizado_id"] == pc["dispositivo"]["id"]


def test_devoluciones_simultaneas_de_una_linea_no_reembolsan_de_mas(
    cliente_real: TestClient,
) -> None:
    """H-01 bajo concurrencia: el importe acumulado se calcula con la venta bloqueada."""
    pc, producto = preparar_pc(cliente_real, stock=5, precio=1000)
    cuerpo = cuerpo_venta(producto, cantidad=3)
    cuerpo["descuento_centimos"] = 1000
    cuerpo["pagos"] = [{"metodo": "YAPE", "importe_centimos": 2000}]
    venta = cliente_real.post(f"{API}/ventas", json=cuerpo, headers=cabeceras(pc))
    assert venta.status_code == 201, venta.text
    detalle_id = venta.json()["detalles"][0]["id"]

    def devolver() -> httpx2.Response:
        return cliente_real.post(
            f"{API}/ventas/{venta.json()['id']}/devoluciones",
            json={
                "id": str(uuid.uuid4()),
                "motivo": "Simultánea",
                "detalles": [{"detalle_venta_id": detalle_id, "cantidad": 1}],
                # Ambos clientes calcularon el importe de la primera unidad.
                "reembolsos": [{"metodo": "YAPE", "importe_centimos": 666}],
            },
            headers=cabeceras(pc),
        )

    respuestas = en_paralelo([devolver, devolver])
    assert sorted(r.status_code for r in respuestas) == [201, 409], [r.text for r in respuestas]
    rechazo = next(r for r in respuestas if r.status_code == 409)
    assert rechazo.json()["error"]["codigo"] == "REEMBOLSO_NO_COINCIDE"
    assert escalar("SELECT sum(importe) * 100 FROM motostock.reembolsos") == 666
