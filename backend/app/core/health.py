"""Rutas mínimas de salud. No exponen configuración ni datos privados."""

from typing import Any

from fastapi import APIRouter, status
from fastapi.responses import JSONResponse

from app.core.db import check_database

router = APIRouter(tags=["salud"])


@router.get("/health/live", summary="Proceso vivo")
def live() -> dict[str, str]:
    return {"estado": "ok"}


@router.get(
    "/health/ready",
    summary="Proceso listo (incluye PostgreSQL)",
    responses={status.HTTP_503_SERVICE_UNAVAILABLE: {"description": "Base de datos no disponible"}},
)
def ready() -> Any:
    if check_database():
        return {"estado": "listo", "base_datos": "ok"}
    return JSONResponse(
        status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
        content={"estado": "no_listo", "base_datos": "no_disponible"},
    )
