"""Fixtures de integración con PostgreSQL real y esquema migrado."""

from __future__ import annotations

import os
import subprocess
import sys
from collections.abc import Iterator
from pathlib import Path
from typing import Any

import pytest
from app.core.db import get_db, get_engine
from app.models.auth import Usuario
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, text
from sqlalchemy.orm import Session, sessionmaker

from tests.integration.apoyo import crear_usuario, iniciar_sesion

RAIZ_BACKEND = Path(__file__).resolve().parents[2]


def _admin_url() -> str:
    url = os.environ.get("TEST_ADMIN_DATABASE_URL")
    if not url:
        raise RuntimeError("TEST_ADMIN_DATABASE_URL no está definida")
    return url


def recrear_esquema(*, probar_downgrade: bool = False) -> None:
    """Borra y recrea el esquema con Alembic. Solo en la base *_test."""
    admin = create_engine(_admin_url(), isolation_level="AUTOCOMMIT")
    with admin.connect() as conexion:
        conexion.execute(text("DROP SCHEMA IF EXISTS motostock CASCADE"))
    admin.dispose()
    entorno = {
        **os.environ,
        "DATABASE_URL": os.environ["TEST_MIGRATION_DATABASE_URL"],
        "MIGRATION_DATABASE_URL": os.environ["TEST_MIGRATION_DATABASE_URL"],
        "APP_ENV": "test",
    }
    comandos = [["alembic", "upgrade", "head"]]
    if probar_downgrade:
        comandos += [["alembic", "downgrade", "base"], ["alembic", "upgrade", "head"]]
    for comando in comandos:
        resultado = subprocess.run(
            [sys.executable, "-m", *comando],
            cwd=RAIZ_BACKEND,
            env=entorno,
            capture_output=True,
            text=True,
            timeout=120,
            check=False,
        )
        if resultado.returncode != 0:
            raise RuntimeError(
                f"Falló {' '.join(comando)}:\n{resultado.stdout}\n{resultado.stderr}"
            )


@pytest.fixture(scope="session", autouse=True)
def esquema_migrado() -> Iterator[None]:
    """Recrea el esquema desde cero y prueba upgrade/downgrade/re-upgrade."""
    recrear_esquema(probar_downgrade=True)
    yield


@pytest.fixture
def sesion_bd() -> Iterator[Session]:
    """Sesión con savepoint: cada prueba se revierte por completo."""
    conexion = get_engine().connect()
    transaccion = conexion.begin()
    fabrica = sessionmaker(
        bind=conexion,
        expire_on_commit=False,
        join_transaction_mode="create_savepoint",
    )
    sesion = fabrica()
    try:
        yield sesion
    finally:
        sesion.close()
        transaccion.rollback()
        conexion.close()


@pytest.fixture
def cliente(sesion_bd: Session) -> Iterator[TestClient]:
    """Cliente HTTP con la sesión de savepoint inyectada como dependencia."""
    from app.main import app

    def _sesion() -> Iterator[Session]:
        yield sesion_bd

    app.dependency_overrides[get_db] = _sesion
    with TestClient(app) as cliente_prueba:
        yield cliente_prueba
    app.dependency_overrides.clear()


@pytest.fixture
def propietario(sesion_bd: Session) -> Usuario:
    return crear_usuario(sesion_bd)


@pytest.fixture
def desktop(cliente: TestClient, propietario: Usuario) -> dict[str, Any]:
    return iniciar_sesion(cliente, tipo="DESKTOP", nombre="PC principal")


@pytest.fixture
def movil(cliente: TestClient, propietario: Usuario) -> dict[str, Any]:
    return iniciar_sesion(cliente, tipo="MOBILE", nombre="Móvil principal")


@pytest.fixture
def cliente_real() -> Iterator[TestClient]:
    """Cliente sin dependencia sustituida: cada petición hace COMMIT real.

    Necesario para concurrencia y para el bootstrap, que abre su propia transacción
    REPEATABLE READ y no ve el savepoint de `cliente`. Recrea el esquema al terminar.
    """
    with Session(get_engine()) as sesion:
        crear_usuario(sesion)
        sesion.commit()
    from app.main import app

    app.dependency_overrides.clear()
    try:
        with TestClient(app) as cliente_prueba:
            yield cliente_prueba
    finally:
        get_engine().dispose()
        recrear_esquema()
