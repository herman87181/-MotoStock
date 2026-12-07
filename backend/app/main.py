"""Punto de entrada de la API MotoStock.

Fase 0: solo salud y preparación de infraestructura. No hay rutas comerciales.
"""

from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import FastAPI

from app.core.config import get_settings
from app.core.db import dispose_engine
from app.core.health import router as health_router

settings = get_settings()
es_produccion = settings.app_env.lower() == "production"


@asynccontextmanager
async def lifespan(_: FastAPI) -> AsyncIterator[None]:
    yield
    dispose_engine()


app = FastAPI(
    title="MotoStock API",
    version=settings.app_version,
    description="API central de MotoStock. Contrato comercial se habilita en fases posteriores.",
    docs_url=None if es_produccion else "/docs",
    redoc_url=None,
    openapi_url=None if es_produccion else "/openapi.json",
    lifespan=lifespan,
)

app.include_router(health_router, prefix=settings.api_prefix)
