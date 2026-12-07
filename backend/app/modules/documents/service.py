"""Generación de etiquetas y comprobantes internos en PDF."""

from __future__ import annotations

import uuid
from decimal import Decimal
from io import BytesIO
from typing import Any
from xml.sax.saxutils import escape
from zoneinfo import ZoneInfo

from reportlab.graphics.barcode import createBarcodeDrawing
from reportlab.lib import colors
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle, getSampleStyleSheet
from reportlab.lib.units import mm
from reportlab.pdfgen import canvas
from reportlab.platypus import (
    Paragraph,
    SimpleDocTemplate,
    Spacer,
    Table,
    TableStyle,
)
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.core.errors import ErrorMotoStock
from app.models.catalog import CodigoBarras, Producto
from app.models.sales import DetalleVenta, Pago, Venta

MAX_ETIQUETAS = 1000

_FORMATOS_BARRA = {
    "CODE_128": "Code128",
    "CODE_39": "Code39",
    "CODE_93": "Code93",
    "EAN_13": "EAN13",
    "EAN_8": "EAN8",
    "UPC_A": "UPCA",
    "ITF": "I2of5",
}


def _decimal_pdf(valor: Decimal) -> str:
    return f"{valor.quantize(Decimal('0.01')):.2f}"


def _soles(valor: Decimal) -> str:
    return f"S/ {_decimal_pdf(valor)}"


def _fecha_lima(fecha: Any) -> str:
    zona = ZoneInfo(get_settings().business_tz)
    return fecha.astimezone(zona).strftime("%d/%m/%Y %H:%M")


def _barcode(codigo: str, formato: str) -> Any:
    nombre = _FORMATOS_BARRA.get(formato.upper(), "Code128")
    try:
        return createBarcodeDrawing(nombre, value=codigo, barHeight=8 * mm, barWidth=0.33 * mm)
    except Exception:  # noqa: BLE001 - cualquier formato no soportado cae a Code128
        try:
            return createBarcodeDrawing(
                "Code128", value=codigo, barHeight=8 * mm, barWidth=0.33 * mm
            )
        except Exception:  # noqa: BLE001 - sin representación válida se omite la barra
            return None


def _recortar(texto: str, maximo: int) -> str:
    limpio = " ".join(texto.split())
    return limpio if len(limpio) <= maximo else limpio[: maximo - 1] + "…"


def _lineas_nombre(texto: str, maximo: int, lineas: int) -> list[str]:
    palabras = " ".join(texto.split()).split(" ")
    resultado: list[str] = []
    actual = ""
    for palabra in palabras:
        candidato = f"{actual} {palabra}".strip()
        if len(candidato) <= maximo:
            actual = candidato
            continue
        if actual:
            resultado.append(actual)
        actual = palabra
        if len(resultado) == lineas:
            break
    if actual and len(resultado) < lineas:
        resultado.append(actual)
    if len(resultado) == lineas and " ".join(resultado) != " ".join(palabras):
        resultado[-1] = _recortar(resultado[-1] + " " + " ".join(palabras), maximo)
    return resultado[:lineas]


def _dibujar_etiqueta(
    lienzo: canvas.Canvas,
    x: float,
    y: float,
    ancho: float,
    alto: float,
    *,
    nombre: str,
    marca: str | None,
    codigo: str,
    formato: str,
    precio: Decimal,
) -> None:
    margen = 2 * mm
    cursor = y + alto - margen
    lienzo.setFillColor(colors.black)
    lienzo.setFont("Helvetica-Bold", 7)
    for linea in _lineas_nombre(nombre, 34, 2):
        cursor -= 7
        lienzo.drawString(x + margen, cursor, linea)
    if marca:
        cursor -= 7
        lienzo.setFont("Helvetica", 6)
        lienzo.drawString(x + margen, cursor, _recortar(marca, 40))
    cursor -= 7
    lienzo.setFont("Helvetica", 6)
    lienzo.drawString(x + margen, cursor, _recortar(codigo, 40))
    dibujo = _barcode(codigo, formato)
    if dibujo is not None:
        alto_barra = 9 * mm
        dibujo.drawOn(lienzo, x + margen, cursor - alto_barra - 1.5 * mm)
    lienzo.setFont("Helvetica-Bold", 8)
    lienzo.drawRightString(x + ancho - margen, y + margen, _soles(precio))


def generar_etiquetas(sesion: Session, items: list[Any]) -> bytes:
    total = sum(item.cantidad for item in items)
    if total > MAX_ETIQUETAS:
        raise ErrorMotoStock(
            "DEMASIADAS_ETIQUETAS",
            f"No se pueden generar más de {MAX_ETIQUETAS} etiquetas por PDF.",
            status_code=422,
        )
    preparadas: list[tuple[Producto, CodigoBarras, int]] = []
    for item in items:
        producto = sesion.get(Producto, item.producto_id)
        if producto is None:
            raise ErrorMotoStock("PRODUCTO_NO_EXISTE", "Producto no encontrado.", status_code=404)
        codigo = sesion.get(CodigoBarras, item.codigo_id)
        if codigo is None or codigo.producto_id != producto.id or not codigo.activo:
            raise ErrorMotoStock(
                "CODIGO_NO_EXISTE",
                "El código no pertenece al producto o está inactivo.",
                status_code=404,
                detalles={"producto_id": str(producto.id)},
            )
        preparadas.append((producto, codigo, item.cantidad))

    salida = BytesIO()
    ancho_pagina, alto_pagina = A4
    columnas, filas = 3, 8
    ancho = ancho_pagina / columnas
    alto = alto_pagina / filas
    lienzo = canvas.Canvas(salida, pagesize=A4)
    indice = 0
    for producto, codigo, cantidad in preparadas:
        for _ in range(cantidad):
            posicion = indice % (columnas * filas)
            if indice > 0 and posicion == 0:
                lienzo.showPage()
            fila = posicion // columnas
            columna = posicion % columnas
            x = columna * ancho
            y = alto_pagina - (fila + 1) * alto
            _dibujar_etiqueta(
                lienzo,
                x,
                y,
                ancho,
                alto,
                nombre=producto.nombre,
                marca=producto.marca,
                codigo=codigo.codigo,
                formato=codigo.formato,
                precio=producto.precio_venta,
            )
            indice += 1
    lienzo.showPage()
    lienzo.save()
    return salida.getvalue()


def _estilos() -> dict[str, ParagraphStyle]:
    base = getSampleStyleSheet()
    return {
        "titulo": ParagraphStyle(
            "TituloNegocio",
            parent=base["Title"],
            fontSize=14,
            leading=17,
            spaceAfter=2,
        ),
        "subtitulo": ParagraphStyle(
            "Subtitulo", parent=base["Normal"], fontSize=8, textColor=colors.grey
        ),
        "normal": ParagraphStyle("NormalFiscal", parent=base["Normal"], fontSize=9, leading=12),
        "aviso": ParagraphStyle(
            "Aviso",
            parent=base["Normal"],
            fontSize=8,
            textColor=colors.HexColor("#7a2e00"),
        ),
        "celda": ParagraphStyle("Celda", parent=base["Normal"], fontSize=8, leading=10),
    }


def generar_comprobante(sesion: Session, venta_id: uuid.UUID) -> bytes:
    venta = sesion.get(Venta, venta_id)
    if venta is None:
        raise ErrorMotoStock("VENTA_NO_EXISTE", "Venta no encontrada.", status_code=404)
    detalles = sesion.scalars(
        select(DetalleVenta)
        .where(DetalleVenta.venta_id == venta.id)
        .order_by(DetalleVenta.nombre_producto, DetalleVenta.id)
    ).all()
    pagos = sesion.scalars(
        select(Pago).where(Pago.venta_id == venta.id).order_by(Pago.metodo)
    ).all()

    estilos = _estilos()
    salida = BytesIO()
    documento = SimpleDocTemplate(
        salida,
        pagesize=A4,
        leftMargin=18 * mm,
        rightMargin=18 * mm,
        topMargin=16 * mm,
        bottomMargin=16 * mm,
        title=f"Comprobante {venta.codigo_venta}",
        author=venta.nombre_negocio_snapshot,
    )
    elementos: list[Any] = [
        Paragraph(escape(venta.nombre_negocio_snapshot), estilos["titulo"]),
        Paragraph(
            "Comprobante interno — no es comprobante tributario",
            estilos["aviso"],
        ),
        Spacer(1, 6),
        Paragraph(f"<b>N.º de venta:</b> {escape(venta.codigo_venta)}", estilos["normal"]),
        Paragraph(f"<b>Fecha (Lima):</b> {_fecha_lima(venta.fecha)}", estilos["normal"]),
        Paragraph(f"<b>Estado:</b> {escape(venta.estado)}", estilos["normal"]),
        Spacer(1, 8),
    ]

    filas: list[list[Any]] = [
        ["Producto", "Cant.", "P. unit.", "Subtotal"],
    ]
    for detalle in detalles:
        filas.append(
            [
                Paragraph(escape(detalle.nombre_producto), estilos["celda"]),
                detalle.cantidad,
                _decimal_pdf(detalle.precio_unitario),
                _decimal_pdf(detalle.subtotal),
            ]
        )
    tabla = Table(filas, colWidths=[90 * mm, 18 * mm, 30 * mm, 30 * mm])
    tabla.setStyle(
        TableStyle(
            [
                ("BACKGROUND", (0, 0), (-1, 0), colors.HexColor("#e8efe8")),
                ("FONTNAME", (0, 0), (-1, 0), "Helvetica-Bold"),
                ("FONTSIZE", (0, 0), (-1, -1), 8),
                ("ALIGN", (1, 1), (-1, -1), "RIGHT"),
                ("VALIGN", (0, 0), (-1, -1), "TOP"),
                ("GRID", (0, 0), (-1, -1), 0.4, colors.HexColor("#c8d0c8")),
                ("BOTTOMPADDING", (0, 0), (-1, -1), 4),
                ("TOPPADDING", (0, 0), (-1, -1), 4),
            ]
        )
    )
    elementos.append(tabla)
    elementos.append(Spacer(1, 8))

    resumen = [
        ["Subtotal", _soles(venta.subtotal)],
        ["Descuento", f"- {_soles(venta.descuento)}"],
        ["Total", _soles(venta.total)],
    ]
    tabla_resumen = Table(resumen, colWidths=[40 * mm, 32 * mm], hAlign="RIGHT")
    tabla_resumen.setStyle(
        TableStyle(
            [
                ("FONTSIZE", (0, 0), (-1, -1), 9),
                ("ALIGN", (1, 0), (1, -1), "RIGHT"),
                ("FONTNAME", (0, -1), (-1, -1), "Helvetica-Bold"),
                ("LINEABOVE", (0, -1), (-1, -1), 0.7, colors.black),
                ("TOPPADDING", (0, 0), (-1, -1), 3),
                ("BOTTOMPADDING", (0, 0), (-1, -1), 3),
            ]
        )
    )
    elementos.append(tabla_resumen)
    elementos.append(Spacer(1, 8))

    if pagos:
        elementos.append(Paragraph("<b>Medios de pago</b>", estilos["normal"]))
        filas_pagos: list[list[Any]] = [["Método", "Importe", "Recibido", "Vuelto"]]
        for pago in pagos:
            filas_pagos.append(
                [
                    pago.metodo,
                    _soles(pago.importe),
                    _soles(pago.efectivo_recibido) if pago.efectivo_recibido is not None else "—",
                    _soles(pago.vuelto) if pago.vuelto is not None else "—",
                ]
            )
        tabla_pagos = Table(filas_pagos, colWidths=[34 * mm, 34 * mm, 34 * mm, 34 * mm])
        tabla_pagos.setStyle(
            TableStyle(
                [
                    ("FONTSIZE", (0, 0), (-1, -1), 8),
                    ("ALIGN", (1, 0), (-1, -1), "RIGHT"),
                    ("FONTNAME", (0, 0), (-1, 0), "Helvetica-Bold"),
                    ("GRID", (0, 0), (-1, -1), 0.4, colors.HexColor("#c8d0c8")),
                    ("TOPPADDING", (0, 0), (-1, -1), 3),
                    ("BOTTOMPADDING", (0, 0), (-1, -1), 3),
                ]
            )
        )
        elementos.append(tabla_pagos)
        elementos.append(Spacer(1, 8))

    elementos.append(
        Paragraph(
            "Este comprobante se generó desde los datos históricos de la venta y no "
            "constituye un comprobante tributario.",
            estilos["subtitulo"],
        )
    )
    documento.build(elementos)
    return salida.getvalue()
