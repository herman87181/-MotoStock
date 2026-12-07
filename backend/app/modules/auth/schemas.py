"""DTOs de autenticación."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator


class DispositivoEntrada(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: uuid.UUID | None = None
    tipo: Literal["MOBILE", "DESKTOP"]
    nombre: str = Field(min_length=1, max_length=100)


class LoginEntrada(BaseModel):
    model_config = ConfigDict(extra="forbid")
    nombre_usuario: str = Field(min_length=1, max_length=80)
    password: str = Field(min_length=1, max_length=256)
    dispositivo: DispositivoEntrada


class RefreshEntrada(BaseModel):
    model_config = ConfigDict(extra="forbid")
    refresh_token: str = Field(min_length=20, max_length=512)


class CambioPasswordEntrada(BaseModel):
    model_config = ConfigDict(extra="forbid")
    password_actual: str = Field(min_length=1, max_length=256)
    password_nuevo: str = Field(min_length=12, max_length=256)

    @field_validator("password_nuevo")
    @classmethod
    def _no_trivial(cls, valor: str) -> str:
        if valor.strip() != valor:
            raise ValueError("la contraseña no debe tener espacios en los extremos")
        return valor


class DispositivoRespuesta(BaseModel):
    id: uuid.UUID
    nombre: str
    tipo: str
    activo: bool
    prefijo_codigo: str
    contador_producto: int
    contador_venta: int


class UsuarioRespuesta(BaseModel):
    id: uuid.UUID
    nombre_usuario: str
    debe_cambiar_password: bool


class ControlRespuesta(BaseModel):
    estado: str
    dispositivo_autorizado_id: uuid.UUID | None
    version_control: int
    generacion_servidor: uuid.UUID
    ultimo_cursor: int


class SesionRespuesta(BaseModel):
    access_token: str
    refresh_token: str
    token_type: Literal["bearer"] = "bearer"
    expiracion: datetime
    usuario: UsuarioRespuesta
    dispositivo: DispositivoRespuesta
    control: ControlRespuesta


class MeRespuesta(BaseModel):
    usuario: UsuarioRespuesta
    dispositivo: DispositivoRespuesta
    sesion_id: uuid.UUID
    control: ControlRespuesta
    tiene_autoridad: bool
