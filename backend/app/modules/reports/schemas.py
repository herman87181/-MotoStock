"""DTOs de reportes."""

from __future__ import annotations

from datetime import date

from pydantic import BaseModel, Field


class MetodoReporte(BaseModel):
    metodo: str
    cobrado_centimos: int
    reembolsado_centimos: int
    neto_centimos: int


class ReporteVentasDiarias(BaseModel):
    fecha: date
    ventas_confirmadas: int
    unidades_vendidas: int
    importe_bruto_centimos: int
    descuentos_centimos: int
    cobrado_centimos: int
    reembolsado_centimos: int
    neto_centimos: int
    metodos: list[MetodoReporte] = Field(default_factory=list)
