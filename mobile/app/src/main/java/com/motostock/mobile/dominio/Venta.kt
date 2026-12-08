package com.motostock.mobile.dominio

/**
 * Validación local de una venta, mismas reglas que `sales.service.registrar_venta`
 * (docs/02): carrito agrupado por SKU, cantidades positivas, stock suficiente,
 * descuento fijo ≤ subtotal, pagos sin método repetido, efectivo cubre su importe,
 * pagos digitales sin "recibido", suma de pagos = total, total cero confirmado.
 */
object ReglasVenta {
    val METODOS = listOf("EFECTIVO", "YAPE", "PLIN")

    data class Linea(val productoId: String, val cantidad: Long, val precioUnitario: Long, val stockDisponible: Long)

    data class Pago(val metodo: String, val importe: Long, val recibido: Long? = null)

    data class Calculo(
        val subtotales: List<Long>,
        val subtotal: Long,
        val descuento: Long,
        val total: Long,
        val descuentosPorLinea: List<Long>,
        val vuelto: Long,
    )

    class VentaInvalida(val codigo: String, mensaje: String) : IllegalArgumentException(mensaje)

    fun calcular(lineas: List<Linea>, descuento: Long, pagos: List<Pago>, confirmarTotalCero: Boolean): Calculo {
        if (lineas.isEmpty()) throw VentaInvalida("CARRITO_VACIO", "Agrega al menos un producto.")
        if (lineas.map { it.productoId }.toSet().size != lineas.size) {
            throw VentaInvalida("PRODUCTO_DUPLICADO", "Agrupa las unidades del mismo producto en una línea.")
        }
        lineas.forEach {
            if (it.cantidad <= 0) throw VentaInvalida("CANTIDAD_INVALIDA", "La cantidad debe ser mayor que cero.")
            if (it.cantidad > it.stockDisponible) {
                throw VentaInvalida("STOCK_INSUFICIENTE", "Stock insuficiente: hay ${it.stockDisponible} unidades.")
            }
        }
        val subtotales = lineas.map {
            try {
                Math.multiplyExact(it.cantidad, it.precioUnitario)
            } catch (e: ArithmeticException) {
                throw VentaInvalida("IMPORTE_FUERA_DE_RANGO", "Importe demasiado alto.")
            }
        }
        subtotales.forEach { if (it > Dinero.CENTIMOS_MAX) throw VentaInvalida("IMPORTE_FUERA_DE_RANGO", "Importe demasiado alto.") }
        val subtotal = try {
            subtotales.fold(0L) { a, b -> Math.addExact(a, b) }
        } catch (e: ArithmeticException) {
            throw VentaInvalida("IMPORTE_FUERA_DE_RANGO", "Importe demasiado alto.")
        }
        if (subtotal > Dinero.CENTIMOS_MAX) throw VentaInvalida("IMPORTE_FUERA_DE_RANGO", "Importe demasiado alto.")
        if (descuento < 0 || descuento > subtotal) {
            throw VentaInvalida("DESCUENTO_INVALIDO", "El descuento no puede superar el subtotal.")
        }
        val total = subtotal - descuento
        validarPagos(pagos, total, confirmarTotalCero)
        val reparto = Dinero.repartirDescuento(subtotales, descuento, lineas.map { it.productoId })
        val vuelto = pagos.filter { it.metodo == "EFECTIVO" }.sumOf { (it.recibido ?: it.importe) - it.importe }
        return Calculo(subtotales, subtotal, descuento, total, reparto, vuelto)
    }

    private fun validarPagos(pagos: List<Pago>, total: Long, confirmarTotalCero: Boolean) {
        val vistos = mutableSetOf<String>()
        pagos.forEach { p ->
            if (p.metodo !in METODOS) throw VentaInvalida("PAGO_INVALIDO", "Método de pago no admitido.")
            if (!vistos.add(p.metodo)) throw VentaInvalida("PAGO_DUPLICADO", "Método de pago repetido; consolida los importes.")
            if (p.importe <= 0) throw VentaInvalida("PAGO_INVALIDO", "El importe del pago debe ser positivo.")
            if (p.metodo == "EFECTIVO") {
                if (p.recibido == null || p.recibido < p.importe) {
                    throw VentaInvalida("EFECTIVO_INSUFICIENTE", "El efectivo recibido debe cubrir el importe.")
                }
            } else if (p.recibido != null) {
                throw VentaInvalida("PAGO_INVALIDO", "Los pagos digitales no aceptan efectivo recibido.")
            }
        }
        if (total == 0L) {
            if (!confirmarTotalCero) throw VentaInvalida("CONFIRMAR_TOTAL_CERO", "La venta tiene total cero; confírmala explícitamente.")
            if (pagos.isNotEmpty()) throw VentaInvalida("PAGO_INVALIDO", "Una venta de total cero no lleva pagos.")
            return
        }
        val suma = try {
            pagos.fold(0L) { a, p -> Math.addExact(a, p.importe) }
        } catch (e: ArithmeticException) {
            throw VentaInvalida("IMPORTE_FUERA_DE_RANGO", "Importe demasiado alto.")
        }
        if (suma != total) throw VentaInvalida("PAGOS_NO_CUADRAN", "La suma de pagos debe igualar el total.")
    }
}
