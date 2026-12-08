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
    # Ventas confirmadas en el día, incluidas las anuladas después: su importe entra en
    # el bruto y su reembolso resta en el día en que ocurre (sin doble resta, AC-17).
    ventas_confirmadas: int
    ventas_anuladas: int = 0
    unidades_vendidas: int
    importe_bruto_centimos: int
    descuentos_centimos: int
    cobrado_centimos: int
    reembolsado_centimos: int
    neto_centimos: int
    metodos: list[MetodoReporte] = Field(default_factory=list)
