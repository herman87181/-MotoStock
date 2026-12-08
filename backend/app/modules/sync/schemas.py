"""DTOs de sincronización offline, recibos y conflictos."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field

EstadoResultado = Literal["PROCESADA", "CONFLICTO", "RECHAZADA", "NO_PROCESADA"]


class OperacionPush(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: uuid.UUID
    tipo: str = Field(min_length=1, max_length=60)
    secuencia_local: int = Field(ge=1, strict=True)
    version_control: int = Field(ge=0, strict=True)
    generacion_servidor: uuid.UUID
    fecha_dispositivo: datetime
    contenido: dict[str, Any]


class PushEntrada(BaseModel):
    model_config = ConfigDict(extra="forbid")
    operaciones: list[OperacionPush] = Field(min_length=1, max_length=50)


class ErrorOperacion(BaseModel):
    codigo: str
    mensaje: str
    detalles: dict[str, Any] = Field(default_factory=dict)


class ResultadoOperacion(BaseModel):
    id: uuid.UUID
    estado: EstadoResultado
    resultado: dict[str, Any] | None = None
    error: ErrorOperacion | None = None
    cursor_final: int


class PushRespuesta(BaseModel):
    resultados: list[ResultadoOperacion]
    cursor_actual: int


class CambioRespuesta(BaseModel):
    cursor: int
    entidad: str
    entidad_id: str
    tipo_cambio: str
    version: int
    contenido: dict[str, Any]


class GrupoCambios(BaseModel):
    grupo_id: uuid.UUID
    cursor_final: int
    cambios: list[CambioRespuesta]


class PullRespuesta(BaseModel):
    grupos: list[GrupoCambios]
    siguiente_cursor: int
    hay_mas: bool
    ultimo_cursor: int


class BootstrapRespuesta(BaseModel):
    cursor: int
    control: dict[str, Any]
    configuracion: dict[str, Any]
    categorias: list[dict[str, Any]]
    productos: list[dict[str, Any]]
    ventas_ultimos_30_dias: list[dict[str, Any]]
    conteos_abiertos: list[dict[str, Any]]


class EstadoSyncRespuesta(BaseModel):
    control: dict[str, Any]
    cursor_central: int
    conflictos_conocidos: int
    ultima_actividad: datetime | None


class ReciboRespuesta(BaseModel):
    id: uuid.UUID
    tipo_operacion: str
    secuencia_local: int | None
    version_control: int
    hash_contenido: str
    estado: str
    resultado: dict[str, Any] | None
    error_codigo: str | None
    error_detalle: dict[str, Any] | None
    recibido_en: datetime
    procesado_en: datetime | None
    resuelto_en: datetime | None


class ConflictoItem(BaseModel):
    id: uuid.UUID
    dispositivo_id: uuid.UUID
    tipo_operacion: str
    secuencia_local: int | None
    version_control: int
    contenido: dict[str, Any]
    error_codigo: str | None
    error_detalle: dict[str, Any] | None
    recibido_en: datetime
    resuelto_en: datetime | None


class ConflictosLista(BaseModel):
    items: list[ConflictoItem]
    siguiente_cursor: str | None


AccionResolucion = Literal["VINCULAR_RECIBO", "REGISTRAR_RECONCILIADA", "DECLARAR_NO_OCURRIDA"]


class ResolucionEntrada(BaseModel):
    """ADR-0002. `datos` según la acción:

    - VINCULAR_RECIBO: `{recibo_id}`.
    - REGISTRAR_RECONCILIADA: `{}` para REGISTRAR_VENTA y ENTRADA (se reejecuta el
      contenido original); `{contenido}` corregido del mismo tipo para el resto.
    - DECLARAR_NO_OCURRIDA: `{}`; para REGISTRAR_VENTA y ENTRADA exige
      `{confirmar_sin_efecto_fisico: true}`.
    """

    model_config = ConfigDict(extra="forbid")
    id_resolucion: uuid.UUID
    motivo: str = Field(min_length=1, max_length=2000)
    accion: AccionResolucion
    datos: dict[str, Any] = Field(default_factory=dict)


class ResolucionRespuesta(BaseModel):
    id: uuid.UUID
    estado: str
    accion: AccionResolucion
    resolucion_id: uuid.UUID
    resuelto_en: datetime
    resultado: dict[str, Any] | None
