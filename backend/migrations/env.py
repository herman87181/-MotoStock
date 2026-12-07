"""Entorno Alembic. Migraciones con URL propia y esquema privado."""

from logging.config import fileConfig

from alembic import context
from sqlalchemy import engine_from_config, pool, text

from app.core.config import get_settings
from app.models import *  # noqa: F401,F403 - registra todas las tablas
from app.models.base import ESQUEMA, Base

config = context.config

if config.config_file_name is not None:
    fileConfig(config.config_file_name)

settings = get_settings()
url_migraciones = settings.url_migraciones
config.set_main_option("sqlalchemy.url", url_migraciones.replace("%", "%%"))

target_metadata = Base.metadata


def _incluir(
    objeto: object,
    nombre: str | None,
    tipo: str,
    reflejado: bool,
    comparar_con: object,
) -> bool:
    if tipo == "table":
        return getattr(objeto, "schema", None) == ESQUEMA
    return True


def run_migrations_offline() -> None:
    context.configure(
        url=url_migraciones,
        target_metadata=target_metadata,
        literal_binds=True,
        dialect_opts={"paramstyle": "named"},
        compare_type=True,
        include_schemas=True,
        version_table_schema=ESQUEMA,
        include_object=_incluir,
    )
    with context.begin_transaction():
        context.run_migrations()


def run_migrations_online() -> None:
    connectable = engine_from_config(
        config.get_section(config.config_ini_section, {}),
        prefix="sqlalchemy.",
        poolclass=pool.NullPool,
    )
    with connectable.connect() as connection:
        connection.execute(text(f'CREATE SCHEMA IF NOT EXISTS "{ESQUEMA}"'))
        connection.commit()
        context.configure(
            connection=connection,
            target_metadata=target_metadata,
            compare_type=True,
            include_schemas=True,
            version_table_schema=ESQUEMA,
            include_object=_incluir,
        )
        with context.begin_transaction():
            context.run_migrations()


if context.is_offline_mode():
    run_migrations_offline()
else:
    run_migrations_online()
