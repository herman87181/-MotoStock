import pytest
from app.main import app
from fastapi.testclient import TestClient


def test_ready_falla_sin_base_de_datos(monkeypatch: pytest.MonkeyPatch) -> None:
    """Un fallo de base de datos debe producir 503 sin filtrar el detalle técnico."""
    monkeypatch.setattr("app.core.health.check_database", lambda: False)

    with TestClient(app) as client:
        respuesta = client.get("/api/v1/health/ready")

    assert respuesta.status_code == 503
    assert respuesta.json() == {"estado": "no_listo", "base_datos": "no_disponible"}
    assert "59999" not in respuesta.text
    assert "postgresql" not in respuesta.text
