"""DTOs de ventas, pagos y devoluciones."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator

MetodoPago = Literal["EFECTIVO", "YAPE", "PLIN"]


class LineaVenta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    producto_id: uuid.UUID
    cantidad: int = Field(gt=0, le=2_000_000_000, strict=True)
    precio_unitario_centimos: int = Field(gt=0, le=999_999_999_999, strict=True)
    version_producto: int = Field(gt=0, strict=True)


class PagoEntrada(BaseModel):
    model_config = ConfigDict(extra="forbid")
    metodo: MetodoPago
    importe_centimos: int = Field(gt=0, le=999_999_999_999, strict=True)
    recibido_centimos: int | None = Field(default=None, ge=0, le=999_999_999_999, strict=True)

    @field_validator("recibido_centimos")
    @classmethod
    def _solo_efectivo(cls, valor: int | None, info: object) -> int | None:
        return valor


class VentaAlta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: uuid.UUID
    codigo_venta: str | None = Field(default=None, min_length=1, max_length=64)
    fecha: datetime | None = None
    productos: list[LineaVenta] = Field(min_length=1, max_length=200)
    descuento_centimos: int = Field(default=0, ge=0, le=999_999_999_999, strict=True)
    confirmar_total_cero: bool = False
    pagos: list[PagoEntrada] = Field(default_factory=list, max_length=10)


class DetalleVentaRespuesta(BaseModel):
    id: uuid.UUID
    producto_id: uuid.UUID
    nombre_producto: str
    codigo_producto: str
    cantidad: int
    precio_unitario_centimos: int
    subtotal_centimos: int
    descuento_asignado_centimos: int
    total_centimos: int


class PagoRespuesta(BaseModel):
    id: uuid.UUID
    metodo: str
    importe_centimos: int
    recibido_centimos: int | None
    vuelto_centimos: int | None


class VentaRespuesta(BaseModel):
    id: uuid.UUID
    codigo_venta: str
    fecha: datetime
    registrado_en: datetime
    estado: str
    nombre_negocio: str
    subtotal_centimos: int
    descuento_centimos: int
    total_centimos: int
    detalles: list[DetalleVentaRespuesta] = Field(default_factory=list)
    pagos: list[PagoRespuesta] = Field(default_factory=list)
    operacion_inventario_id: uuid.UUID
    sincronizacion: str = "SINCRONIZADA"


class VentaResumen(BaseModel):
    id: uuid.UUID
    codigo_venta: str
    fecha: datetime
    estado: str
    total_centimos: int
    unidades: int
    metodos: list[str]


class VentasLista(BaseModel):
    items: list[VentaResumen]
    siguiente_cursor: str | None


class DetalleDevolucionEntrada(BaseModel):
    model_config = ConfigDict(extra="forbid")
    detalle_venta_id: uuid.UUID
    cantidad: int = Field(gt=0, le=2_000_000_000, strict=True)
    reingresa_stock: bool = True


class ReembolsoEntrada(BaseModel):
    model_config = ConfigDict(extra="forbid")
    metodo: MetodoPago
    importe_centimos: int = Field(gt=0, le=999_999_999_999, strict=True)


class DevolucionAlta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: uuid.UUID
    motivo: str = Field(min_length=1, max_length=2000)
    detalles: list[DetalleDevolucionEntrada] = Field(min_length=1, max_length=200)
    reembolsos: list[ReembolsoEntrada] = Field(default_factory=list, max_length=10)
    fecha: datetime | None = None


class AnulacionAlta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id_anulacion: uuid.UUID
    motivo: str = Field(min_length=1, max_length=2000)
    detalles: list[DetalleDevolucionEntrada] = Field(min_length=1, max_length=200)
    reembolsos: list[ReembolsoEntrada] = Field(default_factory=list, max_length=10)
    fecha: datetime | None = None


class DetalleDevolucionRespuesta(BaseModel):
    detalle_venta_id: uuid.UUID
    producto_id: uuid.UUID
    cantidad: int
    reingresa_stock: bool
    importe_centimos: int


class ReembolsoRespuesta(BaseModel):
    id: uuid.UUID
    metodo: str
    importe_centimos: int
    fecha: datetime


class DevolucionRespuesta(BaseModel):
    id: uuid.UUID
    venta_id: uuid.UUID
    tipo: str
    motivo: str
    importe_total_centimos: int
    detalles: list[DetalleDevolucionRespuesta]
    reembolsos: list[ReembolsoRespuesta]
    operacion_inventario_id: uuid.UUID | None
    fecha: datetime
    estado_venta: str


class DevolucionesLista(BaseModel):
    items: list[DevolucionRespuesta]
