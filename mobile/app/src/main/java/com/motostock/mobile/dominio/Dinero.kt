package com.motostock.mobile.dominio

import java.math.BigInteger

/**
 * Reglas de dinero de docs/04, idénticas a `backend/app/modules/sales/service.py`.
 *
 * Todo importe es un `Long` en céntimos; nunca `Double`/`Float`. Los productos
 * intermedios (subtotal × descuento) pueden superar `Long.MAX_VALUE`, así que se
 * calculan con `BigInteger` y el resultado vuelve a `Long`.
 */
object Dinero {
    /** Máximo por importe aceptado por el backend (CENTIMOS_MAX). */
    const val CENTIMOS_MAX: Long = 999_999_999_999L

    class DescuentoInvalido(mensaje: String) : IllegalArgumentException(mensaje)

    /**
     * Reparto del descuento fijo por el método del mayor resto; empates por la clave
     * (UUID de producto) ascendente, para no depender del orden de las líneas.
     */
    fun repartirDescuento(subtotales: List<Long>, descuento: Long, claves: List<String>): List<Long> {
        require(subtotales.size == claves.size) { "subtotales y claves deben tener el mismo tamaño" }
        if (descuento == 0L) return subtotales.map { 0L }
        val total = subtotales.fold(BigInteger.ZERO) { acc, s -> acc + BigInteger.valueOf(s) }
        val d = BigInteger.valueOf(descuento)
        if (total.signum() <= 0) throw DescuentoInvalido("No se puede descontar sobre un total cero.")
        if (d > total) throw DescuentoInvalido("El descuento supera el subtotal.")
        val asignados = LongArray(subtotales.size)
        val restos = Array(subtotales.size) { BigInteger.ZERO }
        subtotales.forEachIndexed { i, s ->
            val producto = BigInteger.valueOf(s) * d
            val (cociente, resto) = producto.divideAndRemainder(total).let { it[0] to it[1] }
            asignados[i] = cociente.toLong()
            restos[i] = resto
        }
        val restante = descuento - asignados.sum()
        val orden = subtotales.indices.sortedWith(
            compareByDescending<Int> { restos[it] }.thenBy { claves[it] },
        )
        orden.take(restante.toInt()).forEach { asignados[it] += 1 }
        return asignados.toList()
    }

    /**
     * Importe acumulado determinista de una devolución:
     * floor(total_linea × acumuladas / cantidad_vendida) − importe ya devuelto.
     */
    fun importeDevolucion(
        totalLinea: Long,
        cantidadVendida: Long,
        devueltasAntes: Long,
        importeAntes: Long,
        cantidad: Long,
    ): Long {
        require(cantidadVendida > 0) { "cantidad vendida debe ser positiva" }
        val acumuladas = BigInteger.valueOf(devueltasAntes + cantidad)
        val acumulado = BigInteger.valueOf(totalLinea) * acumuladas / BigInteger.valueOf(cantidadVendida)
        return acumulado.toLong() - importeAntes
    }

    /** "S/ 1,234.50" sin pasar por coma flotante. */
    fun formatear(centimos: Long): String {
        val negativo = centimos < 0
        val abs = if (negativo) BigInteger.valueOf(centimos).negate() else BigInteger.valueOf(centimos)
        val (enteros, cent) = abs.divideAndRemainder(BigInteger.valueOf(100)).let { it[0] to it[1].toInt() }
        val miles = enteros.toString().reversed().chunked(3).joinToString(",").reversed()
        return (if (negativo) "-" else "") + "S/ " + miles + "." + cent.toString().padStart(2, '0')
    }

    /**
     * Convierte texto del usuario ("12", "12.5", "12,50") a céntimos. Devuelve null si
     * no es un importe válido con máximo dos decimales o supera [CENTIMOS_MAX].
     */
    fun parsear(texto: String): Long? {
        val limpio = texto.trim().replace(',', '.').removePrefix("S/").trim()
        if (limpio.isEmpty()) return null
        val partes = limpio.split('.')
        if (partes.size > 2) return null
        val enteros = partes[0].ifEmpty { "0" }
        val decimales = if (partes.size == 2) partes[1] else ""
        if (!enteros.all { it in '0'..'9' } || !decimales.all { it in '0'..'9' }) return null
        if (decimales.length > 2 || enteros.length > 12) return null
        val valor = BigInteger(enteros) * BigInteger.valueOf(100) + BigInteger(decimales.padEnd(2, '0'))
        if (valor > BigInteger.valueOf(CENTIMOS_MAX)) return null
        return valor.toLong()
    }
}
