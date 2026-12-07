"""DTOs de catálogo y códigos."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator

CENTIMOS = Field(ge=0, le=999_999_999_999, strict=True)


class CategoriaAlta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: uuid.UUID
    nombre: str = Field(min_length=1, max_length=100)
    descripcion: str | None = Field(default=None, max_length=2000)


class CategoriaPatch(BaseModel):
    model_config = ConfigDict(extra="forbid")
    version_esperada: int = Field(gt=0, strict=True)
    nombre: str | None = Field(default=None, min_length=1, max_length=100)
    descripcion: str | None = Field(default=None, max_length=2000)


class CategoriaRespuesta(BaseModel):
    id: uuid.UUID
    nombre: str
    descripcion: str | None
    activo: bool
    version: int
    creado_en: datetime
    actualizado_en: datetime


class CodigoEntrada(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: uuid.UUID
    codigo: str = Field(min_length=1, max_length=128)
    formato: str = Field(min_length=1, max_length=20)


class CodigoAlta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: uuid.UUID
    codigo: str = Field(min_length=1, max_length=128)
    formato: str = Field(min_length=1, max_length=20)
    version_esperada: int = Field(gt=0, strict=True)

    @field_validator("codigo")
    @classmethod
    def _codigo_exacto(cls, valor: str) -> str:
        if not valor or valor.strip() != valor:
            raise ValueError("el código se conserva exacto, sin espacios externos")
        return valor


class CodigoRespuesta(BaseModel):
    id: uuid.UUID
    producto_id: uuid.UUID
    codigo: str
    tipo: str
    formato: str
    activo: bool
    version: int


class ProductoAlta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: uuid.UUID
    categoria_id: uuid.UUID
    nombre: str = Field(min_length=1, max_length=200)
    marca: str | None = Field(default=None, max_length=100)
    numero_parte: str | None = Field(default=None, max_length=100)
    descripcion: str | None = Field(default=None, max_length=4000)
    precio_venta_centimos: int = Field(gt=0, le=999_999_999_999, strict=True)
    stock_inicial: int = Field(default=0, ge=0, le=2_000_000_000, strict=True)
    stock_minimo: int | None = Field(default=None, ge=0, le=2_000_000_000, strict=True)
    codigo_interno: str | None = Field(default=None, min_length=1, max_length=64)
    codigos_fabrica: list[CodigoEntrada] = Field(default_factory=list, max_length=50)
    codigo_interno_barra: CodigoEntrada | None = None

    @field_validator("nombre")
    @classmethod
    def _nombre_no_vacio(cls, valor: str) -> str:
        if not valor.strip():
            raise ValueError("el nombre no puede estar vacío")
        return valor.strip()


class ProductoPatch(BaseModel):
    model_config = ConfigDict(extra="forbid")
    version_esperada: int = Field(gt=0, strict=True)
    categoria_id: uuid.UUID | None = None
    nombre: str | None = Field(default=None, min_length=1, max_length=200)
    marca: str | None = Field(default=None, max_length=100)
    numero_parte: str | None = Field(default=None, max_length=100)
    descripcion: str | None = Field(default=None, max_length=4000)
    precio_venta_centimos: int | None = Field(default=None, gt=0, le=999_999_999_999, strict=True)
    stock_minimo: int | None = Field(default=None, ge=0, le=2_000_000_000, strict=True)


class VersionEsperada(BaseModel):
    model_config = ConfigDict(extra="forbid")
    version_esperada: int = Field(gt=0, strict=True)


class ConfiguracionPatch(BaseModel):
    model_config = ConfigDict(extra="forbid")
    version_esperada: int = Field(gt=0, strict=True)
    nombre_negocio: str | None = Field(default=None, min_length=1, max_length=200)


class ConfiguracionRespuesta(BaseModel):
    nombre_negocio: str
    moneda: str
    zona_horaria: str
    version: int


class ProductoRespuesta(BaseModel):
    id: uuid.UUID
    categoria_id: uuid.UUID
    codigo_interno: str
    nombre: str
    marca: str | None
    numero_parte: str | None
    descripcion: str | None
    precio_venta_centimos: int
    stock_actual: int
    stock_minimo: int | None
    activo: bool
    version: int
    version_stock: int
    creado_en: datetime
    actualizado_en: datetime
    codigos: list[CodigoRespuesta] = Field(default_factory=list)


class ProductosLista(BaseModel):
    items: list[ProductoRespuesta]
    siguiente_cursor: str | None


class CategoriasLista(BaseModel):
    items: list[CategoriaRespuesta]
    siguiente_cursor: str | None


class CodigosLista(BaseModel):
    items: list[CodigoRespuesta]


class BusquedaCodigoRespuesta(BaseModel):
    producto: ProductoRespuesta
    codigo: CodigoRespuesta


TipoCodigo = Literal["FABRICA", "INTERNO"]
