"""Rutas de dispositivos, vinculación y control exclusivo."""

from __future__ import annotations

import uuid
from typing import Annotated, Any

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.core.db import get_db
from app.core.operaciones import Contexto, obtener_contexto
from app.modules.control import service
from app.modules.control.schemas import (
    ControlActivate,
    ControlActivateInicial,
    ControlCancel,
    ControlRelease,
    ControlRequest,
    ControlStatusRespuesta,
    DispositivoItem,
    MotivoEntrada,
    TokenVinculacionRespuesta,
    VinculacionConfirmar,
    VinculacionOpcional,
    VinculacionRespuesta,
)

router = APIRouter(tags=["dispositivos"])
Ctx = Annotated[Contexto, Depends(obtener_contexto)]
Bd = Annotated[Session, Depends(get_db)]


@router.get("/dispositivos", response_model=list[DispositivoItem])
def listar_dispositivos(contexto: Ctx) -> list[DispositivoItem]:
    items = service.listar_dispositivos(contexto.sesion, contexto)
    return [DispositivoItem.model_validate(i) for i in items]


@router.post("/dispositivos/vinculaciones/token", response_model=TokenVinculacionRespuesta)
def crear_token(contexto: Ctx) -> TokenVinculacionRespuesta:
    id_token, token, expiracion = service.crear_token_vinculacion(contexto.sesion, contexto)
    return TokenVinculacionRespuesta(id_token=id_token, token=token, expiracion=expiracion)


@router.post("/dispositivos/vinculaciones/confirmar", response_model=VinculacionRespuesta)
def confirmar_vinculacion(datos: VinculacionConfirmar, contexto: Ctx) -> VinculacionRespuesta:
    return VinculacionRespuesta.model_validate(
        service.confirmar_vinculacion(contexto.sesion, contexto, datos.token)
    )


@router.get("/dispositivos/vinculaciones", response_model=VinculacionOpcional)
def obtener_vinculacion(contexto: Ctx) -> VinculacionOpcional:
    datos = service.obtener_vinculacion(contexto.sesion, contexto)
    return VinculacionOpcional(
        vinculacion=(VinculacionRespuesta.model_validate(datos) if datos is not None else None)
    )


@router.post(
    "/dispositivos/vinculaciones/{vinculacion_id}/revocar",
    response_model=VinculacionRespuesta,
)
def revocar_vinculacion(
    vinculacion_id: uuid.UUID, datos: MotivoEntrada, contexto: Ctx
) -> VinculacionRespuesta:
    return VinculacionRespuesta.model_validate(
        service.revocar_vinculacion(contexto.sesion, contexto, vinculacion_id, datos.motivo)
    )


@router.post("/dispositivos/{dispositivo_id}/revocar")
def revocar_dispositivo(
    dispositivo_id: uuid.UUID, datos: MotivoEntrada, contexto: Ctx
) -> dict[str, Any]:
    return service.revocar_dispositivo(contexto.sesion, contexto, dispositivo_id, datos.motivo)


@router.get("/control/status", response_model=ControlStatusRespuesta)
def estado_control(contexto: Ctx) -> ControlStatusRespuesta:
    return ControlStatusRespuesta.model_validate(service.estado_control(contexto.sesion))


@router.post("/control/request", response_model=ControlStatusRespuesta)
def solicitar_transferencia(datos: ControlRequest, contexto: Ctx) -> ControlStatusRespuesta:
    return ControlStatusRespuesta.model_validate(service.solicitar_transferencia(contexto, datos))


@router.post("/control/release", response_model=ControlStatusRespuesta)
def liberar_transferencia(datos: ControlRelease, contexto: Ctx) -> ControlStatusRespuesta:
    return ControlStatusRespuesta.model_validate(service.liberar_transferencia(contexto, datos))


@router.post("/control/activate", response_model=ControlStatusRespuesta)
def activar_transferencia(datos: ControlActivate, contexto: Ctx) -> ControlStatusRespuesta:
    return ControlStatusRespuesta.model_validate(service.activar_transferencia(contexto, datos))


@router.post("/control/activate-inicial", response_model=ControlStatusRespuesta)
def activar_inicial(datos: ControlActivateInicial, contexto: Ctx) -> ControlStatusRespuesta:
    return ControlStatusRespuesta.model_validate(service.activar_inicial(contexto, datos))


@router.post("/control/cancel", response_model=ControlStatusRespuesta)
def cancelar_transferencia(datos: ControlCancel, contexto: Ctx) -> ControlStatusRespuesta:
    return ControlStatusRespuesta.model_validate(service.cancelar_transferencia(contexto, datos))


@router.get("/control/transfers/{transferencia_id}", response_model=ControlStatusRespuesta)
def obtener_transferencia(transferencia_id: uuid.UUID, contexto: Ctx) -> ControlStatusRespuesta:
    return ControlStatusRespuesta.model_validate(
        service.obtener_transferencia(contexto.sesion, transferencia_id)
    )
