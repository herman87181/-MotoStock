import pytest
from app.main import app
from fastapi.testclient import TestClient


def test_live_responde_sin_datos_sensibles() -> None:
    with TestClient(app) as client:
        respuesta = client.get("/api/v1/health/live")

    assert respuesta.status_code == 200
    assert respuesta.json() == {"estado": "ok"}


@pytest.mark.integration
def test_ready_con_postgresql_real() -> None:
    with TestClient(app) as client:
        respuesta = client.get("/api/v1/health/ready")

    assert respuesta.status_code == 200
    assert respuesta.json() == {"estado": "listo", "base_datos": "ok"}
