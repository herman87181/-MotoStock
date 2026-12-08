"""DTOs de dispositivos, vinculación y control exclusivo."""

from __future__ import annotations

import uuid
from datetime import datetime

from pydantic import BaseModel, ConfigDict, Field


class DispositivoItem(BaseModel):
    id: uuid.UUID
    nombre: str
    tipo: str
    activo: bool
    ultima_conexion: datetime | None
    estado_conexion: str


class TokenVinculacionRespuesta(BaseModel):
    id_token: uuid.UUID
    token: str
    expiracion: datetime


class VinculacionConfirmar(BaseModel):
    model_config = ConfigDict(extra="forbid")
    token: str = Field(min_length=20, max_length=256)


class VinculacionRespuesta(BaseModel):
    id: uuid.UUID
    movil_id: uuid.UUID
    desktop_id: uuid.UUID
    fecha: datetime
    revocado_en: datetime | None


class VinculacionOpcional(BaseModel):
    vinculacion: VinculacionRespuesta | None


class MotivoEntrada(BaseModel):
    model_config = ConfigDict(extra="forbid")
    motivo: str = Field(min_length=1, max_length=500)


class TransferenciaInfo(BaseModel):
    transferencia_id: uuid.UUID
    origen_id: uuid.UUID | None
    destino_id: uuid.UUID | None
    etapa: str | None
    cursor_requerido: int | None
    secuencia_liberada: int | None


class ControlStatusRespuesta(BaseModel):
    estado: str
    dispositivo_autorizado_id: uuid.UUID | None
    version_control: int
    generacion_servidor: uuid.UUID
    ultimo_cursor: int
    transferencia: TransferenciaInfo | None


class ControlRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    transferencia_id: uuid.UUID
    destino_id: uuid.UUID
    version_esperada: int = Field(ge=0, strict=True)
    generacion_servidor: uuid.UUID


class ControlRelease(BaseModel):
    model_config = ConfigDict(extra="forbid")
    transferencia_id: uuid.UUID
    version_control: int = Field(ge=0, strict=True)
    generacion_servidor: uuid.UUID
    secuencia_final: int | None = Field(default=None, ge=0, strict=True)
    cursor_aplicado: int | None = Field(default=None, ge=0, strict=True)
    sin_pendientes: bool


class ControlActivate(BaseModel):
    model_config = ConfigDict(extra="forbid")
    transferencia_id: uuid.UUID
    version_control: int = Field(ge=0, strict=True)
    generacion_servidor: uuid.UUID
    cursor_aplicado: int = Field(ge=0, strict=True)


class ControlActivateInicial(BaseModel):
    """ADR-0006: asignación explícita de la primera autoridad."""

    model_config = ConfigDict(extra="forbid")
    version_control: int = Field(ge=0, strict=True)
    generacion_servidor: uuid.UUID
    cursor_aplicado: int = Field(ge=0, strict=True)


class ControlCancel(BaseModel):
    """ADR-0003 B: cancelación de una transferencia en etapa segura."""

    model_config = ConfigDict(extra="forbid")
    transferencia_id: uuid.UUID
    version_control: int = Field(ge=0, strict=True)
    generacion_servidor: uuid.UUID
    motivo: str = Field(min_length=1, max_length=500)
