package com.motostock.mobile.dominio

import com.motostock.mobile.red.DetalleDevolucionEntrada
import com.motostock.mobile.red.ReembolsoEntrada

/**
 * Cálculo de devoluciones y anulaciones, igual que `desktop/lib/utils/devoluciones.dart`
 * y `importe_devolucion` del backend (vectores compartidos). Solo enteros (céntimos).
 */
object Devoluciones {
    /** Lo ya devuelto de una línea de venta. */
    data class DevueltoLinea(val cantidad: Long = 0, val importeCentimos: Long = 0) {
        fun sumar(cantidad: Long, importe: Long) = DevueltoLinea(this.cantidad + cantidad, importeCentimos + importe)
    }

    /** Unidades a devolver de una línea: aptas (reingresan a stock) y dañadas. */
    data class Cantidades(val aptas: Long = 0, val danadas: Long = 0)

    data class LineaDevolvible(val detalleVentaId: String, val cantidad: Long, val totalCentimos: Long)

    data class Calculo(val detalles: List<DetalleDevolucionEntrada>, val importeCentimos: Long)

    class DevolucionInvalida(val codigo: String, mensaje: String) : IllegalArgumentException(mensaje)

    /**
     * Detalles e importe total en el mismo orden que el servidor: las aptas antes que
     * las dañadas, y el acumulado avanza dentro de la devolución.
     */
    fun calcular(
        lineas: List<LineaDevolvible>,
        previas: Map<String, DevueltoLinea>,
        cantidades: Map<String, Cantidades>,
    ): Calculo {
        val detalles = mutableListOf<DetalleDevolucionEntrada>()
        var total = 0L
        for (linea in lineas) {
            val pedido = cantidades[linea.detalleVentaId] ?: continue
            if (pedido.aptas < 0 || pedido.danadas < 0) throw DevolucionInvalida("CANTIDAD_INVALIDA", "Las cantidades no pueden ser negativas.")
            var acumulado = previas[linea.detalleVentaId] ?: DevueltoLinea()
            for ((cantidad, reingresa) in listOf(pedido.aptas to true, pedido.danadas to false)) {
                if (cantidad <= 0) continue
                if (acumulado.cantidad + cantidad > linea.cantidad) {
                    throw DevolucionInvalida("CANTIDAD_EXCEDIDA", "La devolución supera la cantidad pendiente (${linea.cantidad - acumulado.cantidad}).")
                }
                val importe = Dinero.importeDevolucion(linea.totalCentimos, linea.cantidad, acumulado.cantidad, acumulado.importeCentimos, cantidad)
                acumulado = acumulado.sumar(cantidad, importe)
                total += importe
                detalles += DetalleDevolucionEntrada(linea.detalleVentaId, cantidad, reingresa)
            }
        }
        if (detalles.isEmpty()) throw DevolucionInvalida("SIN_UNIDADES", "Indica al menos una unidad.")
        return Calculo(detalles, total)
    }

    /**
     * Anulación: todas las unidades pendientes vuelven; el propietario indica cuántas de
     * cada línea llegaron dañadas (no reingresan). Sin indicar nada, todas son aptas.
     */
    fun cantidadesDeAnulacion(
        lineas: List<LineaDevolvible>,
        previas: Map<String, DevueltoLinea>,
        danadas: Map<String, Long> = emptyMap(),
    ): Map<String, Cantidades> = lineas.mapNotNull { l ->
        val pendiente = l.cantidad - (previas[l.detalleVentaId]?.cantidad ?: 0)
        if (pendiente <= 0) return@mapNotNull null
        val d = danadas[l.detalleVentaId] ?: 0
        if (d < 0 || d > pendiente) throw DevolucionInvalida("CANTIDAD_INVALIDA", "Las unidades dañadas deben estar entre 0 y $pendiente.")
        l.detalleVentaId to Cantidades(aptas = pendiente - d, danadas = d)
    }.toMap()

    /** Reembolsos: un solo importe por método y la suma exacta del importe calculado (0 → ninguno). */
    fun validarReembolsos(importe: Long, reembolsos: List<ReembolsoEntrada>) {
        if (reembolsos.map { it.metodo }.toSet().size != reembolsos.size) {
            throw DevolucionInvalida("REEMBOLSO_DUPLICADO", "Método de reembolso repetido; consolida los importes.")
        }
        if (reembolsos.any { it.importe_centimos <= 0 }) throw DevolucionInvalida("REEMBOLSO_INVALIDO", "Cada reembolso debe ser mayor que cero.")
        val suma = reembolsos.sumOf { it.importe_centimos }
        if (suma != importe) {
            throw DevolucionInvalida("REEMBOLSO_NO_COINCIDE", "Los reembolsos (${Dinero.formatear(suma)}) deben igualar el importe calculado (${Dinero.formatear(importe)}).")
        }
    }

    /** Lo devuelto por línea a partir de las devoluciones ya registradas. */
    fun devueltoPorLinea(detalles: Iterable<Triple<String, Long, Long>>): Map<String, DevueltoLinea> {
        val r = mutableMapOf<String, DevueltoLinea>()
        for ((id, cantidad, importe) in detalles) r[id] = (r[id] ?: DevueltoLinea()).sumar(cantidad, importe)
        return r
    }

    /** Huella estable del contenido: base de la clave de idempotencia (ver [IdsDeterministas.devolucion]). */
    fun huella(operacion: String, ventaId: String, motivo: String, detalles: List<DetalleDevolucionEntrada>, reembolsos: List<ReembolsoEntrada>, previas: Map<String, DevueltoLinea>): String =
        buildString {
            append(operacion).append('|').append(ventaId).append('|').append(motivo.trim())
            detalles.forEach { append("|d:").append(it.detalle_venta_id).append(':').append(it.cantidad).append(':').append(it.reingresa_stock) }
            reembolsos.sortedBy { it.metodo }.forEach { append("|r:").append(it.metodo).append(':').append(it.importe_centimos) }
            previas.toSortedMap().forEach { (k, v) -> append("|p:").append(k).append(':').append(v.cantidad).append(':').append(v.importeCentimos) }
        }
}
