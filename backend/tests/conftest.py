import os

# El entorno de pruebas usa la base desechable del perfil compose "test".
os.environ.setdefault("APP_ENV", "test")
os.environ.setdefault("LOG_LEVEL", "WARNING")
os.environ.setdefault(
    "DATABASE_URL",
    "postgresql+psycopg://motostock:motostock_dev_only@127.0.0.1:5433/motostock_test",
)
