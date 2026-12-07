"""DTOs de etiquetas y comprobantes internos."""

from __future__ import annotations

import uuid

from pydantic import BaseModel, ConfigDict, Field


class EtiquetaItem(BaseModel):
    model_config = ConfigDict(extra="forbid")
    producto_id: uuid.UUID
    codigo_id: uuid.UUID
    cantidad: int = Field(gt=0, le=500, strict=True)


class EtiquetasAlta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    items: list[EtiquetaItem] = Field(min_length=1, max_length=200)
    formato: str = Field(default="A4", pattern="^A4$")
