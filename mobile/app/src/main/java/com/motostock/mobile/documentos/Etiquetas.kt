package com.motostock.mobile.documentos

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.motostock.mobile.dominio.Dinero

/** Una etiqueta que se pide imprimir: un producto, uno de sus códigos y cuántas copias. */
data class ItemEtiqueta(
    val nombre: String,
    val marca: String?,
    val codigo: String,
    val formato: String,
    val precioCentimos: Long,
    val cantidad: Int,
)

/**
 * Hoja A4 de etiquetas (docs/09): nombre, marca si existe, código humano, barra válida del
 * formato del código y precio con dos decimales. La etiqueta no define el precio vigente.
 */
object Etiquetas {
    const val COLUMNAS = 3
    const val FILAS = 8
    const val POR_HOJA = COLUMNAS * FILAS
    const val CANTIDAD_MAXIMA_POR_ITEM = 500

    private val FORMATOS = mapOf(
        "EAN_13" to BarcodeFormat.EAN_13,
        "EAN_8" to BarcodeFormat.EAN_8,
        "UPC_A" to BarcodeFormat.UPC_A,
        "UPC_E" to BarcodeFormat.UPC_E,
        "CODE_128" to BarcodeFormat.CODE_128,
        "CODE_39" to BarcodeFormat.CODE_39,
        "ITF" to BarcodeFormat.ITF,
        "CODABAR" to BarcodeFormat.CODABAR,
    )

    /** Expande cantidades y reparte en hojas de [POR_HOJA] etiquetas. */
    fun paginar(items: List<ItemEtiqueta>): List<List<ItemEtiqueta>> {
        require(items.all { it.cantidad in 1..CANTIDAD_MAXIMA_POR_ITEM }) { "La cantidad por etiqueta debe estar entre 1 y $CANTIDAD_MAXIMA_POR_ITEM." }
        return items.flatMap { i -> List(i.cantidad) { i } }.chunked(POR_HOJA)
    }

    fun textoPrecio(precioCentimos: Long): String = Dinero.formatear(precioCentimos)

    /**
     * Módulos (barras y espacios) de una fila del código, con las zonas de silencio que
     * agrega el codificador. `true` = barra. Null si el código no es válido para su formato.
     */
    fun modulos(codigo: String, formato: String): BooleanArray? {
        val f = FORMATOS[formato] ?: return null
        return runCatching {
            // Sin margen del codificador: la zona de silencio se agrega aquí según la simbología.
            val m = MultiFormatWriter().encode(codigo, f, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
            val silencio = zonaDeSilencio(formato)
            BooleanArray(m.width + 2 * silencio) { i -> i >= silencio && i < silencio + m.width && m.get(i - silencio, 0) }
        }.getOrNull()
    }

    /** Módulos de silencio a cada lado: 11 en EAN/UPC (≥ el mínimo de cada variante) y 10 en el resto. */
    fun zonaDeSilencio(formato: String): Int = if (formato in setOf("EAN_13", "EAN_8", "UPC_A", "UPC_E")) 11 else 10
}
