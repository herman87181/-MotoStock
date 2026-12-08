"""Errores uniformes de la API."""

from __future__ import annotations

import uuid
from typing import Any

from fastapi import Request
from fastapi.encoders import jsonable_encoder
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import BaseModel


class ErrorMotoStock(Exception):
    def __init__(
        self,
        codigo: str,
        mensaje: str,
        *,
        status_code: int = 400,
        detalles: dict[str, Any] | None = None,
        headers: dict[str, str] | None = None,
    ) -> None:
        super().__init__(mensaje)
        self.codigo = codigo
        self.mensaje = mensaje
        self.status_code = status_code
        self.detalles = detalles or {}
        self.headers = headers


async def manejador_error(request: Request, exc: ErrorMotoStock) -> JSONResponse:
    return JSONResponse(
        status_code=exc.status_code,
        headers=exc.headers,
        content={
            "error": {
                "codigo": exc.codigo,
                "mensaje": exc.mensaje,
                "detalles": exc.detalles,
                "request_id": getattr(request.state, "request_id", str(uuid.uuid4())),
            }
        },
    )


async def manejador_validacion(request: Request, exc: RequestValidationError) -> JSONResponse:
    """Errores de schema con el mismo sobre que el resto (AC-35, RNF-20)."""
    errores = [
        {"campo": ".".join(str(p) for p in e.get("loc", ())), "mensaje": e.get("msg", "")}
        for e in exc.errors()
    ]
    return JSONResponse(
        status_code=422,
        content=jsonable_encoder(
            {
                "error": {
                    "codigo": "VALIDACION_FALLIDA",
                    "mensaje": "La solicitud no cumple el formato esperado.",
                    "detalles": {"errores": errores},
                    "request_id": getattr(request.state, "request_id", str(uuid.uuid4())),
                }
            }
        ),
    )


class ErrorCuerpo(BaseModel):
    codigo: str
    mensaje: str
    detalles: dict[str, Any]
    request_id: str


class ErrorRespuesta(BaseModel):
    error: ErrorCuerpo


RESPUESTAS_ERROR: dict[int | str, dict[str, Any]] = {
    codigo: {"model": ErrorRespuesta, "description": descripcion}
    for codigo, descripcion in (
        (401, "No autenticado o sesión no vigente"),
        (403, "Sin acceso"),
        (404, "No encontrado"),
        (409, "Conflicto de estado, autoridad o idempotencia"),
        (422, "Validación fallida"),
        (429, "Demasiados intentos"),
    )
}
