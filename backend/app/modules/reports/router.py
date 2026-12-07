"""Rutas de reportes diarios y exportación de inventario."""

from __future__ import annotations

import uuid
from datetime import date
from typing import Annotated

from fastapi import APIRouter, Depends, Query, Response

from app.core.operaciones import Contexto, obtener_contexto
from app.modules.reports import service
from app.modules.reports.schemas import ReporteVentasDiarias

router = APIRouter(prefix="/reportes", tags=["reportes"])
Ctx = Annotated[Contexto, Depends(obtener_contexto)]

XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"


@router.get(
    "/ventas-diarias",
    response_model=ReporteVentasDiarias,
    summary="Resumen de ventas del día (Lima)",
)
def ventas_diarias(
    contexto: Ctx,
    fecha: Annotated[str, Query(pattern=r"^\d{4}-\d{2}-\d{2}$")],
) -> ReporteVentasDiarias:
    dia: date = service.validar_fecha(fecha)
    return ReporteVentasDiarias.model_validate(service.ventas_diarias(contexto.sesion, dia))


@router.get(
    "/inventario.xlsx",
    summary="Exportar inventario a Excel",
    response_class=Response,
)
def inventario_xlsx(
    contexto: Ctx,
    categoria_id: uuid.UUID | None = None,
    activo: bool | None = None,
    buscar: str | None = None,
) -> Response:
    contenido = service.inventario_xlsx(
        contexto.sesion,
        categoria_id=categoria_id,
        activo=activo,
        buscar=buscar,
    )
    return Response(
        content=contenido,
        media_type=XLSX_MIME,
        headers={
            "Content-Disposition": 'attachment; filename="inventario.xlsx"',
        },
    )
