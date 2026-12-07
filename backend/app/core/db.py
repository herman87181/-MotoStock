"""Motor SQLAlchemy perezoso y comprobación de disponibilidad de PostgreSQL."""

from __future__ import annotations

import json
import logging
import uuid
from collections.abc import Iterator
from datetime import date, datetime
from decimal import Decimal
from typing import Any

from sqlalchemy import Engine, create_engine, text
from sqlalchemy.orm import DeclarativeBase, Session, sessionmaker

from app.core.config import get_settings

logger = logging.getLogger(__name__)

_engine: Engine | None = None
_session_factory: sessionmaker[Session] | None = None


def _json_default(valor: Any) -> Any:
    """Serializa tipos comunes para las columnas JSONB de auditoría y sync."""
    if isinstance(valor, uuid.UUID):
        return str(valor)
    if isinstance(valor, (datetime, date)):
        return valor.isoformat()
    if isinstance(valor, Decimal):
        return str(valor)
    raise TypeError(f"tipo no serializable en JSON: {type(valor).__name__}")


def _json_dumps(valor: Any) -> str:
    return json.dumps(valor, default=_json_default, ensure_ascii=False)


class Base(DeclarativeBase):
    """Base declarativa de los modelos."""


def crear_motor(url: str, *, timeout: int = 3) -> Engine:
    """Crea un motor con opciones seguras y timeout acotado."""
    return create_engine(
        url,
        pool_pre_ping=True,
        json_serializer=_json_dumps,
        connect_args={
            "application_name": "motostock-backend",
            "connect_timeout": timeout,
        },
    )


def get_engine() -> Engine:
    """Devuelve el motor del proceso, creándolo en la primera llamada."""
    global _engine
    if _engine is None:
        _engine = crear_motor(get_settings().database_url)
    return _engine


def get_session_factory() -> sessionmaker[Session]:
    global _session_factory
    if _session_factory is None:
        _session_factory = sessionmaker(
            bind=get_engine(),
            autoflush=False,
            expire_on_commit=False,
        )
    return _session_factory


def get_db() -> Iterator[Session]:
    """Dependencia FastAPI: una sesión por petición."""
    sesion = get_session_factory()()
    try:
        yield sesion
    finally:
        sesion.close()


def check_database(url: str | None = None) -> bool:
    """Comprueba la conexión sin exponer detalles sensibles."""
    motor: Engine | None = None
    try:
        motor = get_engine() if url is None else crear_motor(url, timeout=2)
        with motor.connect() as conexion:
            conexion.execute(text("SELECT 1"))
    except Exception as exc:  # noqa: BLE001 - el tipo es lo único que se registra
        logger.warning("base_datos_no_disponible", extra={"error_tipo": type(exc).__name__})
        return False
    finally:
        if url is not None and motor is not None:
            motor.dispose()
    return True


def dispose_engine() -> None:
    """Libera el pool al detener el proceso."""
    global _engine, _session_factory
    if _engine is not None:
        _engine.dispose()
    _engine = None
    _session_factory = None
