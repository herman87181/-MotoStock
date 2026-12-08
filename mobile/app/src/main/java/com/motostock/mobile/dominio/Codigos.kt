package com.motostock.mobile.dominio

/**
 * Réplica de `backend/app/core/codigos.py` (docs/04): mismas reglas de simbología,
 * dígito de control y equivalencias UPC-A ↔ EAN-13. Las pruebas leen
 * `contracts/vectores_compartidos.json` para fijar la equivalencia con Python.
 */
object Codigos {
    val FORMATOS: List<String> =
        listOf("EAN_13", "EAN_8", "UPC_A", "UPC_E", "CODE_128", "CODE_39", "ITF", "CODABAR")

    private val LONGITUD_NUMERICA = mapOf("EAN_13" to 13, "EAN_8" to 8, "UPC_A" to 12, "UPC_E" to 8)
    private const val DELIMITADORES_TRANSPORTE = "\r\n\t"

    /** Solo se quitan CR, LF y TAB en los extremos; nada más se normaliza. */
    fun limpiarTransporte(codigo: String): String = codigo.trim { it in DELIMITADORES_TRANSPORTE }

    fun digitoControlGs1(cuerpo: String): Int {
        var suma = 0
        cuerpo.reversed().forEachIndexed { posicion, c ->
            suma += (c - '0') * (if (posicion % 2 == 0) 3 else 1)
        }
        return (10 - suma % 10) % 10
    }

    /** Motivo del rechazo, o null si el código es válido para el formato. */
    fun validar(codigo: String, formato: String): String? {
        if (codigo.isEmpty()) return "el código está vacío"
        if (codigo != stripPython(codigo)) return "el código no debe tener espacios en los extremos"
        if (codigo.any { it.code < 32 || it.code == 127 }) return "el código contiene caracteres de control"
        val longitud = LONGITUD_NUMERICA[formato]
        if (longitud != null) {
            if (!esDigitosAscii(codigo) || codigo.length != longitud) {
                return "$formato debe tener $longitud dígitos"
            }
            if (formato != "UPC_E" && digitoControlGs1(codigo.dropLast(1)) != codigo.last() - '0') {
                return "dígito de control inválido para $formato"
            }
        }
        if (formato == "ITF" && (!esDigitosAscii(codigo) || codigo.length % 2 != 0)) {
            return "ITF debe tener una cantidad par de dígitos"
        }
        if (formato in setOf("CODE_128", "CODE_39", "CODABAR") && !esAscii(codigo)) {
            return "$formato solo admite caracteres ASCII"
        }
        return null
    }

    /** Representaciones del mismo artículo (UPC-A ↔ EAN-13 con cero inicial). */
    fun variantesEquivalentes(codigo: String): List<String> {
        if (esDigitosAscii(codigo)) {
            if (codigo.length == 12) return listOf(codigo, "0$codigo")
            if (codigo.length == 13 && codigo.startsWith("0")) return listOf(codigo, codigo.substring(1))
        }
        return listOf(codigo)
    }

    /** Código interno de producto: MS-{prefijo}-{contador:06d}. */
    fun codigoInternoProducto(prefijo: String, contador: Long): String =
        "MS-$prefijo-" + contador.toString().padStart(6, '0')

    /** Código humano de venta: V-{prefijo}-{n:06d}. */
    fun codigoVenta(prefijo: String, contador: Long): String = "V-$prefijo-" + contador.toString().padStart(6, '0')

    private fun esAscii(s: String) = s.all { it.code < 128 }

    private fun esDigitosAscii(s: String) = s.isNotEmpty() && s.all { it in '0'..'9' }

    /** Espacios que `str.strip()` de Python elimina (str.isspace). */
    private fun esEspacioPython(c: Char): Boolean =
        c in "\t\n\u000B\u000C\r\u001C\u001D\u001E\u001F \u0085\u00A0\u1680\u2028\u2029\u202F\u205F\u3000" ||
            c in '\u2000'..'\u200A'

    private fun stripPython(s: String): String = s.trim { esEspacioPython(it) }
}
