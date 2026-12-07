"""Rutas mínimas de salud. No exponen configuración ni datos privados."""

from fastapi import APIRouter, status
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from app.core.db import check_database

router = APIRouter(tags=["salud"])


class SaludRespuesta(BaseModel):
    estado: str = Field(examples=["ok"])


class PreparacionRespuesta(BaseModel):
    estado: str = Field(examples=["listo", "no_listo"])
    base_datos: str = Field(examples=["ok", "no_disponible"])


@router.get("/health/live", summary="Proceso vivo", response_model=SaludRespuesta)
def live() -> SaludRespuesta:
    return SaludRespuesta(estado="ok")


@router.get(
    "/health/ready",
    summary="Proceso listo (incluye PostgreSQL)",
    response_model=PreparacionRespuesta,
    responses={
        status.HTTP_503_SERVICE_UNAVAILABLE: {
            "model": PreparacionRespuesta,
            "description": "Base de datos no disponible",
        }
    },
)
def ready() -> PreparacionRespuesta | JSONResponse:
    if check_database():
        return PreparacionRespuesta(estado="listo", base_datos="ok")
    return JSONResponse(
        status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
        content=PreparacionRespuesta(estado="no_listo", base_datos="no_disponible").model_dump(),
    )
