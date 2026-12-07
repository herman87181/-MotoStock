"""Esquema, seeds y privilegios de los roles."""

from __future__ import annotations

import os

import pytest
from sqlalchemy import create_engine, text
from sqlalchemy.exc import ProgrammingError


def test_esquema_contiene_25_tablas_y_version() -> None:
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
    assert len([t for t in tablas if t != "alembic_version"]) == 25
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
