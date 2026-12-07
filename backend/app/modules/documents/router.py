"""Rutas de documentos PDF (etiquetas y comprobantes)."""

from __future__ import annotations

import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Response

from app.core.operaciones import Contexto, obtener_contexto
from app.modules.documents import service
from app.modules.documents.schemas import EtiquetasAlta

router = APIRouter(prefix="/documentos", tags=["documentos"])
comprobantes_router = APIRouter(tags=["documentos"])
Ctx = Annotated[Contexto, Depends(obtener_contexto)]
PDF_MIME = "application/pdf"


@router.post("/etiquetas", summary="Generar etiquetas PDF A4", response_class=Response)
def generar_etiquetas(datos: EtiquetasAlta, contexto: Ctx) -> Response:
    contenido = service.generar_etiquetas(contexto.sesion, datos.items)
    return Response(
        content=contenido,
        media_type=PDF_MIME,
        headers={"Content-Disposition": 'attachment; filename="etiquetas.pdf"'},
    )


@comprobantes_router.get(
    "/ventas/{venta_id}/comprobante",
    summary="Comprobante interno PDF",
    response_class=Response,
)
def comprobante(venta_id: uuid.UUID, contexto: Ctx) -> Response:
    contenido = service.generar_comprobante(contexto.sesion, venta_id)
    return Response(
        content=contenido,
        media_type=PDF_MIME,
        headers={"Content-Disposition": (f'attachment; filename="comprobante-{venta_id}.pdf"')},
    )
