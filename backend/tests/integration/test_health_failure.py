"""Comprueba el camino real de error, sin sustituir la función bajo prueba."""

from __future__ import annotations

import json
import os
import subprocess
import sys
from pathlib import Path

from app.core.db import check_database

RAIZ_BACKEND = Path(__file__).resolve().parents[2]
URL_INALCANZABLE = "postgresql+psycopg://motostock:x@127.0.0.1:59999/motostock_test"


def test_check_database_falla_con_puerto_cerrado() -> None:
    assert check_database(URL_INALCANZABLE) is False


def test_ready_devuelve_503_sanitizado_sin_base() -> None:
    """Proceso real con DATABASE_URL inalcanzable: ejercita router y motor."""
    guion = (
        "from fastapi.testclient import TestClient;"
        "from app.main import app;"
        "c=TestClient(app);"
        "r=c.get('/api/v1/health/ready');"
        "print('STATUS=' + str(r.status_code));"
        "print('BODY=' + r.text)"
    )
    entorno = {
        **os.environ,
        "DATABASE_URL": URL_INALCANZABLE,
        "APP_ENV": "test",
        "JWT_SIGNING_KEY": "clave-solo-para-pruebas-locales-32b",
    }
    resultado = subprocess.run(
        [sys.executable, "-c", guion],
        cwd=RAIZ_BACKEND,
        env=entorno,
        capture_output=True,
        text=True,
        timeout=30,
        check=False,
    )
    assert resultado.returncode == 0, resultado.stderr
    lineas = [linea for linea in resultado.stdout.splitlines() if "=" in linea]
    assert lineas[0].startswith("STATUS=")
    assert lineas[0] == "STATUS=503"
    cuerpo = json.loads(lineas[1].removeprefix("BODY="))
    assert cuerpo == {"estado": "no_listo", "base_datos": "no_disponible"}
    assert "59999" not in lineas[1]
    assert "postgresql" not in lineas[1]
