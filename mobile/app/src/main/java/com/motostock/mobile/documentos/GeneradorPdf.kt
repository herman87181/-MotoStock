package com.motostock.mobile.documentos

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.OutputStream

/** PDF con `android.graphics.pdf.PdfDocument` (sin dependencias). Hoja A4 en puntos: 595 × 842. */
object GeneradorPdf {
    private const val ANCHO = 595
    private const val ALTO = 842
    private const val MARGEN = 40f

    fun comprobante(filas: List<FilaDocumento>, salida: OutputStream) {
        val pdf = PdfDocument()
        val normal = Paint().apply { textSize = 12f; isAntiAlias = true }
        val negrita = Paint(normal).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 14f }
        val chica = Paint(normal).apply { textSize = 10f }
        var pagina = 1
        var hoja = pdf.startPage(PdfDocument.PageInfo.Builder(ANCHO, ALTO, pagina).create())
        var y = MARGEN + 12
        for (fila in filas) {
            val pincel = if (fila.negrita) negrita else if (fila.pequena) chica else normal
            if (y > ALTO - MARGEN) {
                pdf.finishPage(hoja)
                hoja = pdf.startPage(PdfDocument.PageInfo.Builder(ANCHO, ALTO, ++pagina).create())
                y = MARGEN + 12
            }
            hoja.canvas.drawText(fila.texto, MARGEN, y, pincel)
            fila.importe?.let { hoja.canvas.drawText(it, ANCHO - MARGEN - pincel.measureText(it), y, pincel) }
            y += pincel.textSize + 6
        }
        pdf.finishPage(hoja)
        try { pdf.writeTo(salida) } finally { pdf.close() }
    }

    fun etiquetas(items: List<ItemEtiqueta>, salida: OutputStream) {
        val pdf = PdfDocument()
        val hojas = Etiquetas.paginar(items)
        val anchoCelda = (ANCHO - 2 * MARGEN) / Etiquetas.COLUMNAS
        val altoCelda = (ALTO - 2 * MARGEN) / Etiquetas.FILAS
        hojas.forEachIndexed { n, etiquetas ->
            val hoja = pdf.startPage(PdfDocument.PageInfo.Builder(ANCHO, ALTO, n + 1).create())
            etiquetas.forEachIndexed { i, e ->
                val x = MARGEN + (i % Etiquetas.COLUMNAS) * anchoCelda
                val y = MARGEN + (i / Etiquetas.COLUMNAS) * altoCelda
                dibujarEtiqueta(hoja.canvas, e, x, y, anchoCelda, altoCelda)
            }
            pdf.finishPage(hoja)
        }
        if (hojas.isEmpty()) pdf.finishPage(pdf.startPage(PdfDocument.PageInfo.Builder(ANCHO, ALTO, 1).create()))
        try { pdf.writeTo(salida) } finally { pdf.close() }
    }

    private fun dibujarEtiqueta(c: Canvas, e: ItemEtiqueta, x: Float, y: Float, ancho: Float, alto: Float) {
        val texto = Paint().apply { textSize = 9f; isAntiAlias = true }
        val fuerte = Paint(texto).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 11f }
        val contorno = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.3f; color = 0xFFBBBBBB.toInt() }
        c.drawRect(x + 2, y + 2, x + ancho - 2, y + alto - 2, contorno)
        val util = ancho - 16
        c.drawText(recortar(e.nombre, fuerte, util), x + 8, y + 15, fuerte)
        e.marca?.let { c.drawText(recortar(it, texto, util), x + 8, y + 26, texto) }
        // Barras: módulo de ancho uniforme (nunca se deforman); la zona de silencio ya viene en la matriz.
        val modulos = Etiquetas.modulos(e.codigo, e.formato)
        val areaTop = y + 30
        val areaAlto = alto - 30 - 26
        if (modulos != null) {
            val ancho1 = util / modulos.size
            val barra = Paint().apply { color = 0xFF000000.toInt(); style = Paint.Style.FILL; isAntiAlias = false }
            var i = 0
            while (i < modulos.size) {
                if (modulos[i]) {
                    var j = i
                    while (j < modulos.size && modulos[j]) j++
                    c.drawRect(x + 8 + i * ancho1, areaTop, x + 8 + j * ancho1, areaTop + areaAlto, barra)
                    i = j
                } else i++
            }
        } else {
            c.drawText("Código no codificable", x + 8, areaTop + 12, texto)
        }
        c.drawText(e.codigo, x + 8, y + alto - 14, texto)
        val precio = Etiquetas.textoPrecio(e.precioCentimos)
        c.drawText(precio, x + ancho - 8 - fuerte.measureText(precio), y + alto - 14, fuerte)
    }

    private fun recortar(t: String, p: Paint, ancho: Float): String {
        if (p.measureText(t) <= ancho) return t
        var n = t.length
        while (n > 1 && p.measureText(t.substring(0, n) + "…") > ancho) n--
        return t.substring(0, n) + "…"
    }
}
