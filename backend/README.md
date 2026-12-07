# Backend MotoStock

FastAPI + SQLAlchemy 2 + Alembic + PostgreSQL. En fase 0 solo expone salud
(`/api/v1/health/live` y `/api/v1/health/ready`); no implementa rutas comerciales.

## Requisitos

- Python 3.13 (fijado en `.python-version` y `pyproject.toml`)
- [uv](https://docs.astral.sh/uv/) 0.12.x
- Docker con Compose para PostgreSQL 17

## Comandos

Desde la raíz del repositorio:

```bash
cp .env.example .env          # ajustar valores locales; nunca versionar
make backend-install          # uv sync --frozen (crea backend/.venv)
make db-up                    # PostgreSQL local en 127.0.0.1:5432
make backend-dev              # uvicorn en 127.0.0.1:8000
make backend-test             # pruebas unitarias
make backend-test-integration # PostgreSQL de pruebas en 5433 + pytest completo
make backend-migrate          # alembic upgrade head (sin revisiones aún)
```

Documentación interactiva en desarrollo: <http://127.0.0.1:8000/docs>.

## Variables

`DATABASE_URL` es obligatoria y no tiene valor por defecto en el código. Compose la
construye para el contenedor; el desarrollo local la toma de `.env`/entorno.
