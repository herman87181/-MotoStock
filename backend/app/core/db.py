"""Motor SQLAlchemy y comprobación de disponibilidad de PostgreSQL."""

import logging

from sqlalchemy import create_engine, text
from sqlalchemy.orm import DeclarativeBase, sessionmaker

from app.core.config import get_settings

logger = logging.getLogger(__name__)

_settings = get_settings()

engine = create_engine(
    _settings.database_url,
    pool_pre_ping=True,
    connect_args={
        "application_name": "motostock-backend",
        "connect_timeout": 3,
    },
)

SessionLocal = sessionmaker(
    bind=engine,
    autoflush=False,
    expire_on_commit=False,
)


class Base(DeclarativeBase):
    """Base declarativa para los modelos de fases posteriores."""


def check_database() -> bool:
    """Comprueba la conexión sin exponer detalles sensibles en la respuesta."""
    try:
        with engine.connect() as connection:
            connection.execute(text("SELECT 1"))
    except Exception as exc:  # noqa: BLE001 - el tipo es lo único que se registra
        logger.warning("base_datos_no_disponible", extra={"error_tipo": type(exc).__name__})
        return False
    return True


def dispose_engine() -> None:
    """Libera el pool al detener el proceso."""
    engine.dispose()
