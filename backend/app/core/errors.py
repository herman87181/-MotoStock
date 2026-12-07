"""Errores uniformes de la API."""

from __future__ import annotations

import uuid
from typing import Any

from fastapi import Request
from fastapi.responses import JSONResponse


class ErrorMotoStock(Exception):
    def __init__(
        self,
        codigo: str,
        mensaje: str,
        *,
        status_code: int = 400,
        detalles: dict[str, Any] | None = None,
    ) -> None:
        super().__init__(mensaje)
        self.codigo = codigo
        self.mensaje = mensaje
        self.status_code = status_code
        self.detalles = detalles or {}


async def manejador_error(request: Request, exc: ErrorMotoStock) -> JSONResponse:
    return JSONResponse(
        status_code=exc.status_code,
        content={
            "error": {
                "codigo": exc.codigo,
                "mensaje": exc.mensaje,
                "detalles": exc.detalles,
                "request_id": getattr(request.state, "request_id", str(uuid.uuid4())),
            }
        },
    )
