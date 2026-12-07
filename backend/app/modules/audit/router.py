"""Rutas de auditoría."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Annotated

from fastapi import APIRouter, Depends, Query

from app.core.operaciones import Contexto, obtener_contexto
from app.modules.audit import service
from app.modules.audit.schemas import AuditoriaItem, AuditoriaLista

router = APIRouter(prefix="/auditoria", tags=["auditoría"])
Ctx = Annotated[Contexto, Depends(obtener_contexto)]


@router.get("", response_model=AuditoriaLista)
def listar(
    contexto: Ctx,
    accion: str | None = None,
    entidad: str | None = None,
    dispositivo_id: uuid.UUID | None = None,
    desde: datetime | None = None,
    hasta: datetime | None = None,
    limite: Annotated[int, Query(ge=1, le=200)] = 50,
    cursor: str | None = None,
) -> AuditoriaLista:
    items, siguiente = service.listar(
        contexto.sesion,
        accion=accion,
        entidad=entidad,
        dispositivo_id=dispositivo_id,
        desde=desde,
        hasta=hasta,
        limite=limite,
        cursor=cursor,
    )
    return AuditoriaLista(
        items=[AuditoriaItem.model_validate(i) for i in items],
        siguiente_cursor=siguiente,
    )


@router.get("/{evento_id}", response_model=AuditoriaItem)
def obtener(evento_id: uuid.UUID, contexto: Ctx) -> AuditoriaItem:
    return AuditoriaItem.model_validate(service.obtener(contexto.sesion, evento_id))
