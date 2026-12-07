"""Configuración del backend cargada desde variables de entorno."""

from __future__ import annotations

from functools import lru_cache
from typing import Literal

from pydantic import Field, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict
from sqlalchemy.engine import make_url


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=None,
        env_file_encoding="utf-8",
        case_sensitive=False,
        extra="ignore",
    )

    app_env: Literal["local", "test", "production"] = "local"
    app_version: str = "0.1.0"
    api_prefix: str = "/api/v1"
    log_level: str = "INFO"
    business_tz: str = "America/Lima"

    database_url: str = Field(min_length=1)
    migration_database_url: str | None = None

    jwt_signing_key: str = Field(min_length=16)
    jwt_issuer: str = "motostock"
    jwt_audience: str = "motostock-clientes"
    access_token_minutos: int = 15
    refresh_token_dias: int = 30

    @field_validator("database_url", "migration_database_url")
    @classmethod
    def _validar_postgres(cls, valor: str | None) -> str | None:
        if valor is None:
            return None
        url = make_url(valor)
        if url.drivername != "postgresql+psycopg":
            raise ValueError("la URL debe usar postgresql+psycopg")
        if not url.database:
            raise ValueError("la URL debe incluir el nombre de la base")
        return valor

    @property
    def es_produccion(self) -> bool:
        return self.app_env == "production"

    @property
    def url_migraciones(self) -> str:
        return self.migration_database_url or self.database_url


@lru_cache
def get_settings() -> Settings:
    """Devuelve la configuración única del proceso."""
    return Settings()  # type: ignore[call-arg]  # los valores llegan por entorno
