"""Punto de entrada de la API MotoStock."""

from __future__ import annotations

import uuid
from collections.abc import AsyncIterator, Awaitable, Callable
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request, Response
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse

from app.core.config import get_settings
from app.core.db import dispose_engine
from app.core.errors import (
    RESPUESTAS_ERROR,
    ErrorMotoStock,
    manejador_error,
    manejador_validacion,
)
from app.core.health import router as health_router
from app.core.logging import configurar_logging
from app.modules.audit.router import router as audit_router
from app.modules.auth.router import router as auth_router
from app.modules.control.router import router as control_router
from app.modules.documents.router import comprobantes_router
from app.modules.documents.router import router as documents_router
from app.modules.inventory.router import router as inventory_router
from app.modules.products.router import router as products_router
from app.modules.reports.router import router as reports_router
from app.modules.sales.router import router as sales_router
from app.modules.sync.router import router as sync_router
from app.realtime.router import router as realtime_router

settings = get_settings()
configurar_logging()


@asynccontextmanager
async def lifespan(_: FastAPI) -> AsyncIterator[None]:
    yield
    dispose_engine()


app = FastAPI(
    title="MotoStock API",
    version=settings.app_version,
    description="API central de MotoStock.",
    docs_url=None if settings.es_produccion else "/docs",
    redoc_url=None,
    openapi_url=None if settings.es_produccion else "/openapi.json",
    lifespan=lifespan,
)

app.add_exception_handler(ErrorMotoStock, manejador_error)  # type: ignore[arg-type]
app.add_exception_handler(RequestValidationError, manejador_validacion)  # type: ignore[arg-type]


@app.middleware("http")
async def identificar_peticion(
    request: Request, call_next: Callable[[Request], Awaitable[Response]]
) -> Response:
    """Adjunta un identificador de petición opaco a cada respuesta y error."""
    request_id = request.headers.get("X-Request-Id") or str(uuid.uuid4())
    request.state.request_id = request_id
    respuesta = await call_next(request)
    respuesta.headers["X-Request-Id"] = request_id
    return respuesta


@app.exception_handler(Exception)
async def error_no_controlado(request: Request, exc: Exception) -> JSONResponse:
    """Errores inesperados con sobre uniforme, sin filtrar detalles internos."""
    return JSONResponse(
        status_code=500,
        content={
            "error": {
                "codigo": "ERROR_INTERNO",
                "mensaje": "Ocurrió un error interno.",
                "detalles": {},
                "request_id": getattr(request.state, "request_id", str(uuid.uuid4())),
            }
        },
    )


app.include_router(health_router, prefix=settings.api_prefix)
app.include_router(auth_router, prefix=settings.api_prefix, responses=RESPUESTAS_ERROR)
app.include_router(products_router, prefix=settings.api_prefix, responses=RESPUESTAS_ERROR)
app.include_router(sales_router, prefix=settings.api_prefix, responses=RESPUESTAS_ERROR)
app.include_router(inventory_router, prefix=settings.api_prefix, responses=RESPUESTAS_ERROR)
app.include_router(control_router, prefix=settings.api_prefix, responses=RESPUESTAS_ERROR)
app.include_router(audit_router, prefix=settings.api_prefix, responses=RESPUESTAS_ERROR)
app.include_router(sync_router, prefix=settings.api_prefix, responses=RESPUESTAS_ERROR)
app.include_router(documents_router, prefix=settings.api_prefix, responses=RESPUESTAS_ERROR)
app.include_router(comprobantes_router, prefix=settings.api_prefix, responses=RESPUESTAS_ERROR)
app.include_router(reports_router, prefix=settings.api_prefix, responses=RESPUESTAS_ERROR)
app.include_router(realtime_router, prefix=settings.api_prefix)
