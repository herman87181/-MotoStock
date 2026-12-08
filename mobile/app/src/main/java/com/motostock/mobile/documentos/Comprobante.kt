package com.motostock.mobile.documentos

import com.motostock.mobile.datos.DetalleVentaEntidad
import com.motostock.mobile.datos.PagoVentaEntidad
import com.motostock.mobile.datos.VentaEntidad
import com.motostock.mobile.dominio.Dinero
import com.motostock.mobile.ui.fechaLima

const val AVISO_NO_TRIBUTARIO = "Comprobante interno — no es comprobante tributario"

/** Una fila del comprobante: texto a la izquierda y, si hay, importe a la derecha. */
data class FilaDocumento(val texto: String, val importe: String? = null, val negrita: Boolean = false, val pequena: Boolean = false)

/**
 * Contenido del comprobante interno (docs/09): negocio (snapshot de la venta), número de
 * venta, fecha de Lima, productos con el nombre histórico, cantidad, precio y subtotal,
 * descuento, total, pagos y vuelto. Todo sale de céntimos enteros. Sin datos de cliente,
 * RUC, dirección, referencia de Yape ni costos.
 */
object Comprobante {
    fun filas(venta: VentaEntidad, detalles: List<DetalleVentaEntidad>, pagos: List<PagoVentaEntidad>, pendienteSincronizar: Boolean): List<FilaDocumento> {
        val f = mutableListOf<FilaDocumento>()
        f += FilaDocumento(venta.nombreNegocio, negrita = true)
        f += FilaDocumento("Venta ${venta.codigoVenta}")
        f += FilaDocumento("Fecha: ${fechaLima(venta.fecha)}")
        if (venta.estado != "CONFIRMADA") f += FilaDocumento("Estado: ${venta.estado.lowercase().replace('_', ' ')}")
        if (pendienteSincronizar) f += FilaDocumento("Pendiente de sincronización con el servidor", pequena = true)
        f += FilaDocumento("")
        detalles.forEach {
            f += FilaDocumento(it.nombreProducto, Dinero.formatear(it.subtotalCentimos))
            f += FilaDocumento("   ${it.cantidad} × ${Dinero.formatear(it.precioUnitarioCentimos)}", pequena = true)
        }
        f += FilaDocumento("")
        if (venta.descuentoCentimos > 0) {
            f += FilaDocumento("Subtotal", Dinero.formatear(venta.subtotalCentimos))
            f += FilaDocumento("Descuento", "-" + Dinero.formatear(venta.descuentoCentimos))
        }
        f += FilaDocumento("TOTAL", Dinero.formatear(venta.totalCentimos), negrita = true)
        pagos.forEach { p ->
            f += FilaDocumento("Pago ${p.metodo}", Dinero.formatear(p.importeCentimos))
            if (p.metodo == "EFECTIVO") {
                p.recibidoCentimos?.let { f += FilaDocumento("   Recibido", Dinero.formatear(it), pequena = true) }
                p.vueltoCentimos?.takeIf { it > 0 }?.let { f += FilaDocumento("   Vuelto", Dinero.formatear(it), pequena = true) }
            }
        }
        f += FilaDocumento("")
        f += FilaDocumento(AVISO_NO_TRIBUTARIO, pequena = true)
        return f
    }
}
