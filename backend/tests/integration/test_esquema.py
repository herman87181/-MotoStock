"""Esquema, seeds y privilegios de los roles."""

from __future__ import annotations

import os

import pytest
from sqlalchemy import create_engine, text
from sqlalchemy.exc import ProgrammingError


def test_esquema_contiene_las_tablas_y_version() -> None:
    """25 tablas de docs/04 más `intentos_login` (H-16)."""
    motor = create_engine(os.environ["TEST_ADMIN_DATABASE_URL"])
    with motor.connect() as conexion:
        tablas = (
            conexion.execute(
                text(
                    "SELECT table_name FROM information_schema.tables "
                    "WHERE table_schema = 'motostock' ORDER BY table_name"
                )
            )
            .scalars()
            .all()
        )
    motor.dispose()
    assert len([t for t in tablas if t != "alembic_version"]) == 26
    assert "intentos_login" in tablas
    assert "alembic_version" in tablas


def test_seeds_de_control_y_configuracion() -> None:
    motor = create_engine(os.environ["TEST_ADMIN_DATABASE_URL"])
    with motor.connect() as conexion:
        control = conexion.execute(
            text("SELECT estado, version_control, ultimo_cursor FROM motostock.control_operativo")
        ).one()
        configuracion = conexion.execute(
            text("SELECT nombre_negocio, moneda, zona_horaria FROM motostock.configuracion_negocio")
        ).one()
    motor.dispose()
    assert control == ("UNASSIGNED", 0, 0)
    assert configuracion == ("MotoStock", "PEN", "America/Lima")


def test_rol_runtime_no_puede_crear_tablas() -> None:
    motor = create_engine(os.environ["TEST_DATABASE_URL"])
    try:
        with pytest.raises(ProgrammingError), motor.begin() as conexion:
            conexion.execute(text("CREATE TABLE motostock.prohibida (id int)"))
    finally:
        motor.dispose()


def test_rol_migracion_si_puede_crear_tablas() -> None:
    motor = create_engine(os.environ["TEST_MIGRATION_DATABASE_URL"])
    try:
        with motor.begin() as conexion:
            conexion.execute(text("CREATE TABLE motostock._prueba_rol (id int)"))
        with motor.begin() as conexion:
            conexion.execute(text("DROP TABLE motostock._prueba_rol"))
    finally:
        motor.dispose()


APPEND_ONLY = {
    "auditoria",
    "movimientos_inventario",
    "cambios_sincronizacion",
    "detalles_venta",
    "pagos",
    "detalles_devolucion",
    "reembolsos",
    "operaciones_inventario",
    "devoluciones",
}


def test_rol_runtime_sin_delete_y_append_only_sin_update() -> None:
    """H-17: el rol runtime no borra nada; los registros comerciales no se editan."""
    motor = create_engine(os.environ["TEST_ADMIN_DATABASE_URL"])
    with motor.connect() as conexion:
        filas = conexion.execute(
            text(
                "SELECT table_name,"
                " has_table_privilege('motostock_app', 'motostock.' || table_name, 'DELETE'),"
                " has_table_privilege('motostock_app', 'motostock.' || table_name, 'UPDATE')"
                " FROM information_schema.tables"
                " WHERE table_schema = 'motostock' AND table_name <> 'alembic_version'"
            )
        ).all()
    motor.dispose()
    borrables = [t for t, delete, _ in filas if delete]
    editables_indebidas = [t for t, _, update in filas if update and t in APPEND_ONLY]
    assert borrables == []
    assert editables_indebidas == []
    assert {t for t, _, update in filas if update} >= {"ventas", "operaciones_sincronizacion"}


def test_rol_runtime_no_puede_borrar_ventas_ni_recibos() -> None:
    motor = create_engine(os.environ["TEST_DATABASE_URL"])
    try:
        for tabla in ("ventas", "operaciones_sincronizacion"):
            with pytest.raises(ProgrammingError), motor.begin() as conexion:
                conexion.execute(text(f"DELETE FROM motostock.{tabla}"))
    finally:
        motor.dispose()
