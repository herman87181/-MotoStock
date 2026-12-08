"""Sondeos de auditoría fases 1-4. Cada prueba PASA si reproduce el defecto.

Se ejecutan contra la base *_test con los fixtures reales del repositorio.
No forman parte del repo: son evidencia de auditoría.
"""

from __future__ import annotations

import io
import uuid
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from app.core.db import get_engine
from fastapi.testclient import TestClient
from openpyxl import load_workbook
from sqlalchemy import text
from sqlalchemy.exc import DBAPIError

from tests.integration.apoyo import cabeceras, crear_categoria, crear_producto, iniciar_sesion
# `cliente_real` vive en tests/integration/conftest.py desde las correcciones.
from tests.integration.test_concurrencia import (
    cuerpo_venta,
    escalar,
    preparar_pc,
)

API = "/api/v1"
pytestmark = pytest.mark.integration


def evidencia(titulo: str, **datos: Any) -> None:
    print(f"\n[EVIDENCIA] {titulo}: " + "; ".join(f"{k}={v}" for k, v in datos.items()))


def _venta(cliente: TestClient, pc: dict, producto: dict, cantidad: int, descuento: int) -> dict:
    total = producto["precio_venta_centimos"] * cantidad - descuento
    cuerpo = cuerpo_venta(producto, cantidad)
    cuerpo["descuento_centimos"] = descuento
    cuerpo["pagos"] = [{"metodo": "YAPE", "importe_centimos": total}]
    r = cliente.post(f"{API}/ventas", json=cuerpo, headers=cabeceras(pc))
    assert r.status_code == 201, r.text
    return dict(r.json())


def _devolver(cliente: TestClient, pc: dict, venta: dict, cantidad: int, importe: int) -> Any:
    return cliente.post(
        f"{API}/ventas/{venta['id']}/devoluciones",
        json={
            "id": str(uuid.uuid4()),
            "motivo": "sondeo",
            "detalles": [
                {
                    "detalle_venta_id": venta["detalles"][0]["id"],
                    "cantidad": cantidad,
                    "reingresa_stock": True,
                }
            ],
            "reembolsos": [{"metodo": "YAPE", "importe_centimos": importe}],
        },
        headers=cabeceras(pc),
    )


def test_s01_devoluciones_parciales_reembolsan_mas_de_lo_cobrado(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=10, precio=700)
    venta = _venta(cliente_real, pc, producto, cantidad=3, descuento=100)  # total 2000
    importes = []
    for _ in range(3):
        # El servidor exige que el reembolso iguale su cálculo: lo pedimos y lo usamos.
        prueba = _devolver(cliente_real, pc, venta, 1, 1)
        calculado = prueba.json()["error"]["detalles"]["importe_calculado_centimos"]
        r = _devolver(cliente_real, pc, venta, 1, calculado)
        assert r.status_code == 201, r.text
        importes.append(calculado)
    reembolsado = escalar("SELECT sum(importe) * 100 FROM motostock.reembolsos")
    evidencia(
        "reembolsos parciales",
        total_cobrado=2000,
        importes=importes,
        total_reembolsado=int(reembolsado),
    )
    assert int(reembolsado) > 2000


def test_s02_anulacion_parcial_deja_venta_anulada_con_unidades_vendidas(
    cliente_real: TestClient,
) -> None:
    pc, producto = preparar_pc(cliente_real, stock=10, precio=1000)
    venta = _venta(cliente_real, pc, producto, cantidad=3, descuento=0)
    r = cliente_real.post(
        f"{API}/ventas/{venta['id']}/anular",
        json={
            "id_anulacion": str(uuid.uuid4()),
            "motivo": "sondeo",
            "detalles": [
                {
                    "detalle_venta_id": venta["detalles"][0]["id"],
                    "cantidad": 1,
                    "reingresa_stock": True,
                }
            ],
            "reembolsos": [{"metodo": "YAPE", "importe_centimos": 1000}],
        },
        headers=cabeceras(pc),
    )
    resto = _devolver(cliente_real, pc, venta, 2, 2000)
    evidencia(
        "anulación con 1 de 3 unidades",
        anulacion=r.status_code,
        estado=r.json().get("estado_venta"),
        devolver_resto=resto.status_code,
        codigo=resto.json().get("error", {}).get("codigo"),
    )
    assert r.status_code == 200 and r.json()["estado_venta"] == "ANULADA"
    assert resto.status_code == 409


def test_s03_push_con_contenido_mal_formado_da_500(cliente_real: TestClient) -> None:
    pc, _ = preparar_pc(cliente_real)
    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")
    pc["control_version"] = _autoridad_al_movil(cliente_real, pc, movil)
    cliente_sin_excepciones = TestClient(cliente_real.app, raise_server_exceptions=False)
    r = cliente_sin_excepciones.post(
        f"{API}/sync/push",
        json={
            "operaciones": [
                {
                    "id": str(uuid.uuid4()),
                    "tipo": "CREAR_CATEGORIA",
                    "secuencia_local": 1,
                    "version_control": pc["control_version"],
                    "fecha_dispositivo": datetime.now(UTC).isoformat(),
                    "contenido": {"id": str(uuid.uuid4())},  # falta nombre
                }
            ]
        },
        headers=cabeceras(movil),
    )
    recibos = escalar("SELECT count(*) FROM motostock.operaciones_sincronizacion")
    evidencia("push mal formado", status=r.status_code, cuerpo=r.text[:200], recibos=recibos)
    assert r.status_code == 500


def _autoridad_al_movil(cliente: TestClient, pc: dict, movil: dict) -> int:
    estado = cliente.get(f"{API}/control/status", headers=cabeceras(pc)).json()
    tid = str(uuid.uuid4())
    r = cliente.post(
        f"{API}/control/request",
        json={
            "transferencia_id": tid,
            "destino_id": movil["dispositivo"]["id"],
            "version_esperada": estado["version_control"],
        },
        headers=cabeceras(pc),
    )
    assert r.status_code == 200, r.text
    estado = r.json()
    r = cliente.post(
        f"{API}/control/activate",
        json={
            "transferencia_id": tid,
            "version_control": estado["version_control"],
            "cursor_aplicado": estado["ultimo_cursor"],
        },
        headers=cabeceras(movil),
    )
    assert r.status_code == 200, r.text
    return int(r.json()["version_control"])


def _sobre(seq: int, version: int, tipo: str, contenido: dict) -> dict:
    return {
        "id": str(uuid.uuid4()),
        "tipo": tipo,
        "secuencia_local": seq,
        "version_control": version,
        "fecha_dispositivo": datetime.now(UTC).isoformat(),
        "contenido": contenido,
    }


def test_s04_tras_conflicto_el_servidor_procesa_la_siguiente_secuencia(
    cliente_real: TestClient,
) -> None:
    pc, producto = preparar_pc(cliente_real, stock=1)
    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")
    version = _autoridad_al_movil(cliente_real, pc, movil)
    venta_sin_stock = cuerpo_venta(producto, cantidad=5)
    venta_sin_stock["codigo_venta"] = None
    del venta_sin_stock["codigo_venta"]
    r1 = cliente_real.post(
        f"{API}/sync/push",
        json={"operaciones": [_sobre(1, version, "REGISTRAR_VENTA", venta_sin_stock)]},
        headers=cabeceras(movil),
    )
    r2 = cliente_real.post(
        f"{API}/sync/push",
        json={
            "operaciones": [
                _sobre(
                    2,
                    version,
                    "ENTRADA",
                    {
                        "id": str(uuid.uuid4()),
                        "productos": [{"producto_id": producto["id"], "cantidad": 3}],
                    },
                )
            ]
        },
        headers=cabeceras(movil),
    )
    evidencia(
        "conflicto y siguiente lote",
        primero=r1.json()["resultados"][0]["estado"],
        segundo=r2.json()["resultados"][0]["estado"],
    )
    assert r1.json()["resultados"][0]["estado"] == "CONFLICTO"
    assert r2.json()["resultados"][0]["estado"] == "PROCESADA"


def test_s05_release_sin_secuencia_final_confia_en_el_cliente(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=5)
    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")
    _autoridad_al_movil(cliente_real, pc, movil)
    estado = cliente_real.get(f"{API}/control/status", headers=cabeceras(pc)).json()
    tid = str(uuid.uuid4())
    r = cliente_real.post(
        f"{API}/control/request",
        json={
            "transferencia_id": tid,
            "destino_id": pc["dispositivo"]["id"],
            "version_esperada": estado["version_control"],
        },
        headers=cabeceras(pc),
    )
    assert r.status_code == 200, r.text
    # El móvil "olvida" declarar su secuencia final (podría tener 10 ventas sin enviar).
    r = cliente_real.post(
        f"{API}/control/release",
        json={
            "transferencia_id": tid,
            "version_control": r.json()["version_control"],
            "sin_pendientes": True,
        },
        headers=cabeceras(movil),
    )
    evidencia("release sin secuencia_final", status=r.status_code, etapa=r.json().get("transferencia"))
    assert r.status_code == 200


def test_s06_primer_login_movil_obtiene_autoridad_sin_bootstrap(cliente_real: TestClient) -> None:
    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")
    evidencia("primer login móvil", control=movil["control"]["estado"])
    assert movil["control"]["estado"] == "MOBILE_ACTIVE"


def test_s07_pull_tras_venta_no_trae_stock_del_producto(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=5)
    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")
    cursor = escalar("SELECT ultimo_cursor FROM motostock.control_operativo")
    r = cliente_real.post(f"{API}/ventas", json=cuerpo_venta(producto, 2), headers=cabeceras(pc))
    assert r.status_code == 201
    pull = cliente_real.get(
        f"{API}/sync/pull", params={"cursor": cursor}, headers=cabeceras(movil)
    ).json()
    cambios = [c for g in pull["grupos"] for c in g["cambios"]]
    entidades = [c["entidad"] for c in cambios]
    texto = str(cambios)
    evidencia(
        "pull tras venta de 2 uds (stock 5→3)",
        entidades=entidades,
        menciona_stock_actual="stock_actual" in texto,
        menciona_stock_resultante="stock_resultante" in texto,
    )
    assert "producto" not in entidades and "stock_resultante" not in texto


def test_s08_excel_escribe_formulas_de_nombres_de_producto(cliente_real: TestClient) -> None:
    pc = iniciar_sesion(cliente_real)
    categoria = crear_categoria(cliente_real, pc)
    estado = cliente_real.get(f"{API}/control/status", headers=cabeceras(pc)).json()
    pc["control_version"] = estado["version_control"]
    crear_producto(
        cliente_real, pc, categoria_id=categoria["id"], nombre='=HYPERLINK("http://x","clic")'
    )
    r = cliente_real.get(f"{API}/reportes/inventario.xlsx", headers=cabeceras(pc))
    hoja = load_workbook(io.BytesIO(r.content)).active
    celda = hoja["B2"]
    evidencia("xlsx nombre con =", valor=celda.value, tipo_celda=celda.data_type)
    assert celda.data_type == "f"


def test_s09_rol_runtime_puede_borrar_ventas_y_recibos(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=5)
    r = cliente_real.post(f"{API}/ventas", json=cuerpo_venta(producto, 1), headers=cabeceras(pc))
    assert r.status_code == 201
    resultados = {}
    with get_engine().connect() as conexion:
        usuario = conexion.execute(text("SELECT current_user")).scalar_one()
        conexion.rollback()
        for tabla in ("operaciones_sincronizacion", "ventas", "auditoria", "pagos"):
            transaccion = conexion.begin()
            try:
                conexion.execute(text(f"DELETE FROM motostock.{tabla} WHERE false"))
                resultados[tabla] = "DELETE permitido"
            except DBAPIError as exc:
                resultados[tabla] = type(exc.orig).__name__
            finally:
                transaccion.rollback()
    evidencia("privilegios", rol=usuario, **resultados)
    assert usuario == "motostock_app"
    assert resultados["operaciones_sincronizacion"] == "DELETE permitido"
    assert resultados["ventas"] == "DELETE permitido"


def test_s10_importe_fuera_de_rango_da_500(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=100, precio=999_999_999_999)
    cuerpo = cuerpo_venta(producto, cantidad=2)
    cuerpo["pagos"] = [
        {"metodo": "YAPE", "importe_centimos": 999_999_999_999},
        {"metodo": "PLIN", "importe_centimos": 999_999_999_999},
    ]
    cliente = TestClient(cliente_real.app, raise_server_exceptions=False)
    r = cliente.post(f"{API}/ventas", json=cuerpo, headers=cabeceras(pc))
    evidencia("subtotal 1.999.999.999.998 céntimos", status=r.status_code)
    assert r.status_code == 500


def test_s11_bootstrap_trunca_ventas_a_200(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=300, precio=100)
    for _ in range(205):
        r = cliente_real.post(
            f"{API}/ventas", json=cuerpo_venta(producto, 1), headers=cabeceras(pc)
        )
        assert r.status_code == 201
    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")
    datos = cliente_real.get(f"{API}/sync/bootstrap", headers=cabeceras(movil)).json()
    ventas = datos["ventas_ultimos_30_dias"]
    evidencia(
        "bootstrap",
        ventas_en_bd=205,
        ventas_en_bootstrap=len(ventas),
        trae_detalles="detalles" in ventas[0],
    )
    assert len(ventas) == 200


def test_s12_venta_online_con_fecha_retroactiva(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=5)
    cuerpo = cuerpo_venta(producto, 1)
    hace_un_ano = datetime.now(UTC) - timedelta(days=365)
    cuerpo["fecha"] = hace_un_ano.isoformat()
    r = cliente_real.post(f"{API}/ventas", json=cuerpo, headers=cabeceras(pc))
    evidencia("venta REST de PC con fecha -365 días", status=r.status_code, fecha=r.json().get("fecha"))
    assert r.status_code == 201


def test_s13_logout_de_pc_siempre_bloqueado(cliente_real: TestClient) -> None:
    pc = iniciar_sesion(cliente_real)
    r = cliente_real.post(f"{API}/auth/logout", headers=cabeceras(pc))
    evidencia("logout PC", status=r.status_code, codigo=r.json()["error"]["codigo"])
    assert r.status_code == 409


def test_s14_sin_limite_de_intentos_de_login(cliente_real: TestClient) -> None:
    codigos = []
    for _ in range(25):
        r = cliente_real.post(
            f"{API}/auth/login",
            json={
                "nombre_usuario": "propietario",
                "password": "incorrecta-xxxx",
                "dispositivo": {"tipo": "DESKTOP", "nombre": "PC"},
            },
        )
        codigos.append(r.status_code)
    evidencia("25 logins fallidos", codigos=sorted(set(codigos)))
    assert 429 not in codigos


def test_s15_asociar_dos_veces_el_mismo_codigo_al_mismo_producto(
    cliente_real: TestClient,
) -> None:
    pc, producto = preparar_pc(cliente_real, stock=1)
    cliente = TestClient(cliente_real.app, raise_server_exceptions=False)
    codigos = []
    version = producto["version"]
    for _ in range(2):
        r = cliente.post(
            f"{API}/productos/{producto['id']}/codigos",
            json={
                "id": str(uuid.uuid4()),
                "codigo": "7750000000017",
                "formato": "EAN_13",
                "version_esperada": version,
            },
            headers=cabeceras(pc),
        )
        codigos.append(r.status_code)
        if r.status_code < 300:
            version = cliente.get(
                f"{API}/productos/{producto['id']}", headers=cabeceras(pc)
            ).json()["version"]
    evidencia("mismo código dos veces", codigos=codigos)


def test_s16_codigo_ean_con_checksum_invalido_aceptado(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=1)
    r = cliente_real.post(
        f"{API}/productos/{producto['id']}/codigos",
        json={
            "id": str(uuid.uuid4()),
            "codigo": "7750000000010",  # dígito de control correcto sería 7
            "formato": "CUALQUIER_COSA",
            "version_esperada": producto["version"],
        },
        headers=cabeceras(pc),
    )
    evidencia("EAN-13 con checksum inválido y formato libre", status=r.status_code)
    assert r.status_code == 201


def test_s17_conteo_no_se_puede_confirmar_si_hubo_una_venta(cliente_real: TestClient) -> None:
    pc, producto = preparar_pc(cliente_real, stock=10)
    conteo_id = str(uuid.uuid4())
    r = cliente_real.post(
        f"{API}/inventario/conteos",
        json={"id": conteo_id, "tipo": "PARCIAL", "producto_ids": [producto["id"]]},
        headers=cabeceras(pc),
    )
    assert r.status_code == 201, r.text
    version = r.json()["version"]
    cliente_real.post(f"{API}/ventas", json=cuerpo_venta(producto, 1), headers=cabeceras(pc))
    r = cliente_real.patch(
        f"{API}/inventario/conteos/{conteo_id}/detalles",
        json={
            "version_esperada": version,
            "detalles": [{"producto_id": producto["id"], "cantidad_contada": 9}],
        },
        headers=cabeceras(pc),
    )
    assert r.status_code == 200, r.text
    r = cliente_real.post(
        f"{API}/inventario/conteos/{conteo_id}/confirmar",
        json={"version_esperada": r.json()["version"], "motivo": "conteo", "aceptar_no_contados": False},
        headers=cabeceras(pc),
    )
    evidencia("confirmar conteo tras una venta", status=r.status_code, codigo=r.json().get("error", {}).get("codigo"))
    assert r.status_code == 409


def test_s18_vincular_recibo_ajeno_oculta_una_venta_en_conflicto(
    cliente_real: TestClient,
) -> None:
    pc, producto = preparar_pc(cliente_real, stock=1)
    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")
    version = _autoridad_al_movil(cliente_real, pc, movil)
    entrada = _sobre(
        1,
        version,
        "ENTRADA",
        {"id": str(uuid.uuid4()), "productos": [{"producto_id": producto["id"], "cantidad": 1}]},
    )
    venta = cuerpo_venta(producto, cantidad=50)
    sobre_venta = _sobre(2, version, "REGISTRAR_VENTA", venta)
    r = cliente_real.post(
        f"{API}/sync/push", json={"operaciones": [entrada, sobre_venta]}, headers=cabeceras(movil)
    )
    estados = [x["estado"] for x in r.json()["resultados"]]
    assert estados == ["PROCESADA", "CONFLICTO"], r.text
    # Se "resuelve" la venta física de 50 unidades vinculándola al recibo de la ENTRADA.
    r = cliente_real.post(
        f"{API}/sync/conflicts/{sobre_venta['id']}/resolve",
        json={
            "id_resolucion": str(uuid.uuid4()),
            "motivo": "sondeo",
            "accion": "VINCULAR_RECIBO",
            "datos": {"recibo_id": entrada["id"]},
        },
        headers=cabeceras(movil),
    )
    ventas = escalar("SELECT count(*) FROM motostock.ventas")
    evidencia("resolver venta con recibo de entrada", status=r.status_code, ventas_registradas=ventas)
    assert r.status_code == 200 and ventas == 0


def test_s19_push_sin_autoridad_queda_como_conflicto_y_bloquea_logout(
    cliente_real: TestClient,
) -> None:
    pc, _ = preparar_pc(cliente_real)
    movil = iniciar_sesion(cliente_real, tipo="MOBILE", nombre="Móvil")
    r = cliente_real.post(
        f"{API}/sync/push",
        json={
            "operaciones": [
                _sobre(1, pc["control_version"], "CREAR_CATEGORIA",
                       {"id": str(uuid.uuid4()), "nombre": "Offline"})
            ]
        },
        headers=cabeceras(movil),
    )
    logout = cliente_real.post(f"{API}/auth/logout", headers=cabeceras(movil))
    evidencia(
        "push de móvil sin autoridad",
        estado=r.json()["resultados"][0]["estado"],
        codigo=r.json()["resultados"][0]["error"]["codigo"],
        logout=logout.status_code,
        logout_codigo=logout.json()["error"]["codigo"],
    )
    assert r.json()["resultados"][0]["estado"] == "CONFLICTO"
    assert logout.status_code == 409
