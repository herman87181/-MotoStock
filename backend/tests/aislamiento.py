"""Reglas de aislamiento de la base de pruebas, reutilizables por conftest y tests."""

from __future__ import annotations

import os

from sqlalchemy.engine import make_url


def validar_url_pruebas(url_texto: str) -> str:
    url = make_url(url_texto)
    if url.drivername != "postgresql+psycopg":
        raise RuntimeError("TEST_DATABASE_URL debe usar postgresql+psycopg")
    if not url.database or not url.database.endswith("_test"):
        raise RuntimeError("TEST_DATABASE_URL debe apuntar a una base terminada en _test")
    principal = os.environ.get("DATABASE_URL")
    if principal and make_url(principal) == url:
        raise RuntimeError("TEST_DATABASE_URL no puede ser igual a DATABASE_URL")
    return url_texto


def configurar_entorno_pruebas() -> None:
    url = os.environ.get("TEST_DATABASE_URL")
    if not url:
        raise RuntimeError(
            "TEST_DATABASE_URL no está definida. Ejecuta "
            "`make backend-test-integration` o exporta la URL de pruebas."
        )
    os.environ["APP_ENV"] = "test"
    os.environ["LOG_LEVEL"] = "WARNING"
    os.environ["JWT_SIGNING_KEY"] = "clave-solo-para-pruebas-locales-32b"
    os.environ["DATABASE_URL"] = validar_url_pruebas(url)
