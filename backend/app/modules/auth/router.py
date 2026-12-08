"""Rutas de autenticación."""

from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, Depends, Request, Response, status
from sqlalchemy.orm import Session

from app.core.db import get_db
from app.core.operaciones import Contexto, obtener_contexto_password_temporal
from app.models.control import ControlOperativo
from app.modules.auth import service
from app.modules.auth.schemas import (
    CambioPasswordEntrada,
    DispositivoRespuesta,
    LoginEntrada,
    MeRespuesta,
    RefreshEntrada,
    SesionRespuesta,
    UsuarioRespuesta,
)
from app.modules.auth.service import control_respuesta, dispositivo_respuesta

router = APIRouter(prefix="/auth", tags=["auth"])
Bd = Annotated[Session, Depends(get_db)]
# Estas rutas siguen disponibles con contraseña temporal (H-23).
Ctx = Annotated[Contexto, Depends(obtener_contexto_password_temporal)]


@router.post("/login", response_model=SesionRespuesta, summary="Iniciar sesión")
def login(datos: LoginEntrada, sesion: Bd, request: Request) -> SesionRespuesta:
    ip = request.client.host if request.client is not None else "desconocida"
    return service.login(sesion, datos, ip=ip)


@router.post("/refresh", response_model=SesionRespuesta, summary="Renovar tokens")
def refresh(datos: RefreshEntrada, sesion: Bd) -> SesionRespuesta:
    return service.refresh(sesion, datos.refresh_token)


@router.post("/logout", status_code=status.HTTP_204_NO_CONTENT, summary="Cerrar sesión")
def logout(contexto: Ctx) -> Response:
    service.logout(contexto.sesion, contexto)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.get("/me", response_model=MeRespuesta, summary="Sesión actual")
def me(contexto: Ctx) -> MeRespuesta:
    control = contexto.sesion.get(ControlOperativo, 1)
    assert control is not None
    return MeRespuesta(
        usuario=UsuarioRespuesta(
            id=contexto.usuario.id,
            nombre_usuario=contexto.usuario.nombre_usuario,
            debe_cambiar_password=contexto.usuario.debe_cambiar_password,
        ),
        dispositivo=DispositivoRespuesta.model_validate(
            dispositivo_respuesta(contexto.dispositivo).model_dump()
        ),
        sesion_id=contexto.sesion_actual.id,
        control=control_respuesta(control),
        tiene_autoridad=control.dispositivo_autorizado_id == contexto.dispositivo.id,
    )


@router.post(
    "/change-password",
    status_code=status.HTTP_204_NO_CONTENT,
    summary="Cambiar contraseña y revocar sesiones",
)
def change_password(datos: CambioPasswordEntrada, contexto: Ctx) -> Response:
    service.cambiar_password(contexto.sesion, contexto, datos.password_actual, datos.password_nuevo)
    return Response(status_code=status.HTTP_204_NO_CONTENT)
