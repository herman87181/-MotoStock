import pytest

from tests.aislamiento import validar_url_pruebas


@pytest.mark.parametrize(
    "url",
    [
        "postgresql+psycopg://u:p@127.0.0.1:5432/motostock",
        "postgresql+psycopg://u:p@127.0.0.1:5433/motostock",
        "sqlite:///motostock_test.db",
    ],
)
def test_rechaza_url_peligrosa(url: str, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.delenv("DATABASE_URL", raising=False)
    with pytest.raises(RuntimeError):
        validar_url_pruebas(url)


def test_acepta_base_de_pruebas(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("DATABASE_URL", "postgresql+psycopg://u:p@127.0.0.1:5432/motostock")
    url = "postgresql+psycopg://u:p@127.0.0.1:5433/motostock_test"
    assert validar_url_pruebas(url) == url
