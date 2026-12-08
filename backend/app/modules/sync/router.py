"""Rutas de sincronización offline, bootstrap y conflictos."""

from __future__ import annotations

import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from app.core.db import get_db
from app.core.operaciones import Contexto, obtener_contexto
from app.modules.sync import service
from app.modules.sync.schemas import (
    BootstrapRespuesta,
    ConflictosLista,
    EstadoSyncRespuesta,
    PullRespuesta,
    PushEntrada,
    PushRespuesta,
    ReciboRespuesta,
    ResolucionEntrada,
    ResolucionRespuesta,
)

router = APIRouter(prefix="/sync", tags=["sincronización"])
Ctx = Annotated[Contexto, Depends(obtener_contexto)]
Bd = Annotated[Session, Depends(get_db)]


@router.get("/bootstrap", response_model=BootstrapRespuesta)
def bootstrap(contexto: Ctx) -> BootstrapRespuesta:
    return BootstrapRespuesta.model_validate(service.bootstrap(contexto))


@router.post("/push", response_model=PushRespuesta)
def push(datos: PushEntrada, contexto: Ctx) -> PushRespuesta:
    return PushRespuesta.model_validate(service.push(contexto, datos.operaciones))


@router.get("/pull", response_model=PullRespuesta)
def pull(
    contexto: Ctx,
    cursor: Annotated[int, Query(ge=0)] = 0,
    limite_grupos: Annotated[int, Query(ge=1, le=100)] = 50,
) -> PullRespuesta:
    return PullRespuesta.model_validate(
        service.pull(contexto.sesion, cursor=cursor, limite_grupos=limite_grupos)
    )


@router.get("/status", response_model=EstadoSyncRespuesta)
def estado(contexto: Ctx) -> EstadoSyncRespuesta:
    return EstadoSyncRespuesta.model_validate(service.estado(contexto))


@router.get("/operations/{operacion_id}", response_model=ReciboRespuesta)
def obtener_recibo(operacion_id: uuid.UUID, contexto: Ctx) -> ReciboRespuesta:
    return ReciboRespuesta.model_validate(service.obtener_recibo(contexto, operacion_id))


@router.get("/conflicts", response_model=ConflictosLista)
def listar_conflictos(
    contexto: Ctx,
    estado: str | None = None,
    limite: Annotated[int, Query(ge=1, le=200)] = 50,
    cursor: str | None = None,
) -> ConflictosLista:
    return ConflictosLista.model_validate(
        service.listar_conflictos(contexto, estado_filtro=estado, limite=limite, cursor=cursor)
    )


@router.post("/conflicts/{conflicto_id}/resolve", response_model=ResolucionRespuesta)
def resolver_conflicto(
    conflicto_id: uuid.UUID, datos: ResolucionEntrada, contexto: Ctx
) -> ResolucionRespuesta:
    return ResolucionRespuesta.model_validate(
        service.resolver_conflicto(
            contexto,
            conflicto_id,
            datos.id_resolucion,
            datos.motivo,
            datos.accion,
            datos.datos,
        )
    )
