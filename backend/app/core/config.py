"""Configuración del backend cargada desde variables de entorno."""

from functools import lru_cache

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=None,
        env_file_encoding="utf-8",
        case_sensitive=False,
        extra="ignore",
    )

    app_env: str = "local"
    app_version: str = "0.1.0"
    api_prefix: str = "/api/v1"
    log_level: str = "INFO"
    business_tz: str = "America/Lima"

    database_url: str = Field(min_length=1)


@lru_cache
def get_settings() -> Settings:
    """Devuelve la configuración única del proceso."""
    return Settings()  # type: ignore[call-arg]  # los valores llegan por entorno
