"""DTOs de auditoría."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Any

from pydantic import BaseModel


class AuditoriaItem(BaseModel):
    id: uuid.UUID
    usuario_id: uuid.UUID | None
    dispositivo_id: uuid.UUID | None
    actor_tipo: str
    accion: str
    entidad: str
    entidad_id: str | None
    valor_anterior: dict[str, Any] | None
    valor_nuevo: dict[str, Any] | None
    motivo: str | None
    fecha_operacion: datetime
    fecha_servidor: datetime
    operacion_id: uuid.UUID | None


class AuditoriaLista(BaseModel):
    items: list[AuditoriaItem]
    siguiente_cursor: str | None
