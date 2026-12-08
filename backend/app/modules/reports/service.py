"""Reporte diario de ventas y exportación de inventario."""

from __future__ import annotations

import uuid
from datetime import UTC, date, datetime, time, timedelta
from decimal import Decimal
from io import BytesIO
from typing import Any
from zoneinfo import ZoneInfo

from openpyxl import Workbook
from openpyxl.cell.cell import Cell
from sqlalchemy import func, or_, select
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.core.errors import ErrorMotoStock
from app.models.catalog import Categoria, Producto
from app.models.sales import DetalleVenta, Pago, Reembolso, Venta
from app.modules.reports.schemas import MetodoReporte, ReporteVentasDiarias
from app.modules.sales.service import a_centimos


def _rango_dia(fecha: date) -> tuple[datetime, datetime]:
    zona = ZoneInfo(get_settings().business_tz)
    inicio = datetime.combine(fecha, time.min, tzinfo=zona)
    fin = inicio + timedelta(days=1)
    return inicio.astimezone(UTC), fin.astimezone(UTC)


def ventas_diarias(sesion: Session, fecha: date) -> dict[str, Any]:
    inicio, fin = _rango_dia(fecha)
    ventas = sesion.scalars(select(Venta).where(Venta.fecha >= inicio, Venta.fecha < fin)).all()
    ventas_confirmadas = len(ventas)
    bruto = sum((a_centimos(v.subtotal) for v in ventas), 0)
    descuentos = sum((a_centimos(v.descuento) for v in ventas), 0)
    unidades = 0
    if ventas:
        unidades = int(
            sesion.scalar(
                select(func.coalesce(func.sum(DetalleVenta.cantidad), 0)).where(
                    DetalleVenta.venta_id.in_([v.id for v in ventas])
                )
            )
            or 0
        )
    pagos = sesion.execute(
        select(Pago.metodo, func.sum(Pago.importe))
        .where(Pago.fecha >= inicio, Pago.fecha < fin)
        .group_by(Pago.metodo)
    ).all()
    reembolsos = sesion.execute(
        select(Reembolso.metodo, func.sum(Reembolso.importe))
        .where(Reembolso.fecha >= inicio, Reembolso.fecha < fin)
        .group_by(Reembolso.metodo)
    ).all()
    cobrado_por_metodo = {metodo: a_centimos(total or Decimal(0)) for metodo, total in pagos}
    reembolsado_por_metodo = {
        metodo: a_centimos(total or Decimal(0)) for metodo, total in reembolsos
    }
    metodos = sorted(set(cobrado_por_metodo) | set(reembolsado_por_metodo))
    cobrado = sum(cobrado_por_metodo.values())
    reembolsado = sum(reembolsado_por_metodo.values())
    return ReporteVentasDiarias(
        fecha=fecha,
        ventas_confirmadas=ventas_confirmadas,
        ventas_anuladas=sum(1 for v in ventas if v.estado == "ANULADA"),
        unidades_vendidas=unidades,
        importe_bruto_centimos=bruto,
        descuentos_centimos=descuentos,
        cobrado_centimos=cobrado,
        reembolsado_centimos=reembolsado,
        neto_centimos=cobrado - reembolsado,
        metodos=[
            MetodoReporte(
                metodo=metodo,
                cobrado_centimos=cobrado_por_metodo.get(metodo, 0),
                reembolsado_centimos=reembolsado_por_metodo.get(metodo, 0),
                neto_centimos=cobrado_por_metodo.get(metodo, 0)
                - reembolsado_por_metodo.get(metodo, 0),
            )
            for metodo in metodos
        ],
    ).model_dump()


def inventario_xlsx(
    sesion: Session,
    *,
    categoria_id: uuid.UUID | None,
    activo: bool | None,
    buscar: str | None,
) -> bytes:
    consulta = select(Producto, Categoria.nombre).join(
        Categoria, Categoria.id == Producto.categoria_id
    )
    if categoria_id is not None:
        consulta = consulta.where(Producto.categoria_id == categoria_id)
    if activo is not None:
        consulta = consulta.where(Producto.activo == activo)
    if buscar:
        patron = f"%{buscar.strip()}%"
        consulta = consulta.where(
            or_(
                Producto.nombre.ilike(patron),
                Producto.marca.ilike(patron),
                Producto.codigo_interno.ilike(patron),
            )
        )
    consulta = consulta.order_by(Producto.nombre, Producto.id)
    libro = Workbook()
    hoja = libro.active
    hoja.title = "Inventario"
    hoja.append(
        [
            "Código interno",
            "Nombre",
            "Marca",
            "Número de parte",
            "Categoría",
            "Precio venta (PEN)",
            "Stock actual",
            "Stock mínimo",
            "Activo",
        ]
    )
    for producto, categoria in sesion.execute(consulta).all():
        hoja.append(
            [
                producto.codigo_interno,
                producto.nombre,
                producto.marca or "",
                producto.numero_parte or "",
                categoria,
                Decimal(producto.precio_venta),
                producto.stock_actual,
                producto.stock_minimo if producto.stock_minimo is not None else "",
                "Sí" if producto.activo else "No",
            ]
        )
    for fila in hoja.iter_rows(min_row=2):
        for celda in fila:
            _texto_seguro(celda)
        fila[5].number_format = "#,##0.00"
    hoja.freeze_panes = "A2"
    for columna, ancho in {"A": 22, "B": 40, "C": 18, "D": 18, "E": 24}.items():
        hoja.column_dimensions[columna].width = ancho
    salida = BytesIO()
    libro.save(salida)
    return salida.getvalue()


_INICIO_FORMULA = ("=", "+", "-", "@", "\t", "\r")


def _texto_seguro(celda: Cell) -> None:
    """Fuerza texto literal: openpyxl convierte en fórmula todo str que empieza por '='.

    docs/09: sanitizar valores de texto para evitar fórmulas inyectadas. Además se marca
    quotePrefix en los prefijos peligrosos para que Excel no lo reinterprete al editar.
    """
    if not isinstance(celda.value, str):
        return
    celda.data_type = "s"
    if celda.value.startswith(_INICIO_FORMULA):
        celda.quotePrefix = True


def validar_fecha(fecha_texto: str) -> date:
    try:
        return date.fromisoformat(fecha_texto)
    except ValueError as exc:
        raise ErrorMotoStock(
            "FECHA_INVALIDA", "La fecha debe tener formato YYYY-MM-DD.", status_code=422
        ) from exc
