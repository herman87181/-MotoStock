"""DTOs de inventario y conteos."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator


class ProductoCantidad(BaseModel):
    model_config = ConfigDict(extra="forbid")
    producto_id: uuid.UUID
    cantidad: int = Field(gt=0, le=2_000_000_000, strict=True)


class EntradaAlta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: uuid.UUID
    proveedor: str | None = Field(default=None, max_length=200)
    motivo: str | None = Field(default=None, max_length=2000)
    productos: list[ProductoCantidad] = Field(min_length=1, max_length=200)
    fecha: datetime | None = None


class SalidaAlta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: uuid.UUID
    tipo: Literal["PERDIDA_DANO", "DEVOLUCION_PROVEEDOR"]
    motivo: str = Field(min_length=1, max_length=2000)
    productos: list[ProductoCantidad] = Field(min_length=1, max_length=200)
    fecha: datetime | None = None


class AjusteLinea(BaseModel):
    model_config = ConfigDict(extra="forbid")
    producto_id: uuid.UUID
    delta: int = Field(le=2_000_000_000, ge=-2_000_000_000, strict=True)
    version_stock: int = Field(gt=0, strict=True)

    @field_validator("delta")
    @classmethod
    def _delta_no_cero(cls, valor: int) -> int:
        if valor == 0:
            raise ValueError("el ajuste debe tener un delta distinto de cero")
        return valor


class AjusteAlta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: uuid.UUID
    motivo: str = Field(min_length=1, max_length=2000)
    productos: list[AjusteLinea] = Field(min_length=1, max_length=200)
    fecha: datetime | None = None


class RevertirAlta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id_reversa: uuid.UUID
    motivo: str = Field(min_length=1, max_length=2000)


class MovimientoRespuesta(BaseModel):
    id: uuid.UUID
    producto_id: uuid.UUID
    cantidad: int
    stock_anterior: int
    stock_resultante: int
    creado_en: datetime


class OperacionRespuesta(BaseModel):
    id: uuid.UUID
    tipo: str
    usuario_id: uuid.UUID
    dispositivo_id: uuid.UUID
    proveedor: str | None
    motivo: str | None
    operacion_original_id: uuid.UUID | None
    fecha: datetime
    registrado_en: datetime
    movimientos: list[MovimientoRespuesta] = Field(default_factory=list)


class OperacionesLista(BaseModel):
    items: list[OperacionRespuesta]
    siguiente_cursor: str | None


class KardexItem(BaseModel):
    movimiento_id: uuid.UUID
    operacion_id: uuid.UUID
    tipo_operacion: str
    motivo: str | None
    cantidad: int
    stock_anterior: int
    stock_resultante: int
    creado_en: datetime


class KardexLista(BaseModel):
    items: list[KardexItem]
    siguiente_cursor: str | None


class ConteoAlta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: uuid.UUID
    tipo: Literal["GENERAL", "PARCIAL"]
    producto_ids: list[uuid.UUID] = Field(default_factory=list, max_length=2000)
    fecha: datetime | None = None


class DetalleConteoEntrada(BaseModel):
    model_config = ConfigDict(extra="forbid")
    producto_id: uuid.UUID
    cantidad_contada: int | None = Field(default=None, ge=0, le=2_000_000_000, strict=True)
    observacion: str | None = Field(default=None, max_length=2000)


class ConteoDetallePatch(BaseModel):
    model_config = ConfigDict(extra="forbid")
    version_esperada: int = Field(gt=0, strict=True)
    detalles: list[DetalleConteoEntrada] = Field(min_length=1, max_length=2000)


class ConteoConfirmar(BaseModel):
    model_config = ConfigDict(extra="forbid")
    version_esperada: int = Field(gt=0, strict=True)
    motivo: str = Field(min_length=1, max_length=2000)
    aceptar_no_contados: bool = False


class ConteoCancelar(BaseModel):
    model_config = ConfigDict(extra="forbid")
    version_esperada: int = Field(gt=0, strict=True)


class DetalleConteoRespuesta(BaseModel):
    producto_id: uuid.UUID
    stock_esperado: int
    cantidad_contada: int | None
    version_stock: int
    observacion: str | None


class ConteoRespuesta(BaseModel):
    id: uuid.UUID
    tipo: str
    estado: str
    iniciado_en: datetime
    finalizado_en: datetime | None
    operacion_ajuste_id: uuid.UUID | None
    version: int
    detalles: list[DetalleConteoRespuesta] = Field(default_factory=list)


class ConteosLista(BaseModel):
    items: list[ConteoRespuesta]
    siguiente_cursor: str | None


class InventarioItem(BaseModel):
    producto_id: uuid.UUID
    codigo_interno: str
    nombre: str
    stock_actual: int
    stock_minimo: int | None
    activo: bool
    version_stock: int


class InventarioLista(BaseModel):
    items: list[InventarioItem]
    siguiente_cursor: str | None
