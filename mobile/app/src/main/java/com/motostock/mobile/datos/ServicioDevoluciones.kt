package com.motostock.mobile.datos

import com.motostock.mobile.dominio.Devoluciones
import com.motostock.mobile.dominio.Devoluciones.Cantidades
import com.motostock.mobile.dominio.Devoluciones.DevueltoLinea
import com.motostock.mobile.dominio.Devoluciones.LineaDevolvible
import com.motostock.mobile.dominio.IdsDeterministas
import com.motostock.mobile.red.AnulacionAlta
import com.motostock.mobile.red.ApiMotoStock
import com.motostock.mobile.red.CabecerasMutacion
import com.motostock.mobile.red.DevolucionAlta
import com.motostock.mobile.red.DevolucionRespuesta
import com.motostock.mobile.red.ReembolsoEntrada

/**
 * Devoluciones y anulaciones desde el móvil.
 *
 * El contrato NO las admite offline (docs/05: "No admitir devoluciones, anulaciones ni
 * otros tipos offline"; RN-63: "anulaciones/devoluciones online"), así que no pasan por
 * la cola: son llamadas REST con `Idempotency-Key`, `X-Control-Version` y
 * `X-Generacion-Servidor`, y solo si este móvil tiene la autoridad vigente. El importe
 * se calcula con la misma fórmula que el servidor; el servidor sigue siendo quien valida.
 *
 * La clave de idempotencia y el ID del recurso se derivan del contenido y de lo ya
 * devuelto ([IdsDeterministas.devolucion]): reintentar tras una respuesta perdida usa los
 * mismos IDs y produce un solo efecto, y no se reutilizan para un contenido distinto.
 */
class ServicioDevoluciones(private val db: BaseDatos, private val api: ApiMotoStock) {
    private val dao = db.dao()

    data class VentaDevolvible(
        val venta: VentaEntidad,
        val detalles: List<DetalleVentaEntidad>,
        val pagos: List<PagoVentaEntidad>,
        val previas: Map<String, DevueltoLinea>,
        val devoluciones: List<DevolucionRespuesta> = emptyList(),
    ) {
        val lineas: List<LineaDevolvible> get() = detalles.map { LineaDevolvible(it.id, it.cantidad, it.totalCentimos) }
        fun pendiente(detalleId: String): Long =
            (detalles.firstOrNull { it.id == detalleId }?.cantidad ?: 0) - (previas[detalleId]?.cantidad ?: 0)
        val puedeAnular: Boolean get() = venta.estado == "CONFIRMADA" && previas.isEmpty()
        val puedeDevolver: Boolean get() = venta.estado == "CONFIRMADA" || venta.estado == "DEVUELTA_PARCIAL"
    }

    /** Carga la venta y lo ya devuelto (REST). Falla con mensaje claro si no se puede devolver desde aquí. */
    suspend fun preparar(ventaId: String): VentaDevolvible {
        val base = cargar(ventaId)
        if (base.venta.estado == "ANULADA" || base.venta.estado == "DEVUELTA_TOTAL" || base.venta.estado == EstadoOperacion.NO_OCURRIDA) {
            throw OperacionRechazada("VENTA_CERRADA", "La venta ya está ${base.venta.estado.lowercase().replace('_', ' ')}.")
        }
        return base
    }

    private suspend fun cargar(ventaId: String): VentaDevolvible {
        exigirAutoridad()
        val venta = dao.venta(ventaId) ?: throw OperacionRechazada("VENTA_NO_EXISTE", "Venta no encontrada.")
        if (venta.origenLocal) {
            throw OperacionRechazada("VENTA_SIN_SINCRONIZAR", "Esta venta aún no está sincronizada; sincroniza antes de devolverla.")
        }
        val registradas = api.listarDevoluciones(ventaId).items.sortedBy { it.fecha }
        return VentaDevolvible(venta, dao.detallesVenta(ventaId), dao.pagosVenta(ventaId), previasDe(registradas), registradas)
    }

    private fun previasDe(devoluciones: List<DevolucionRespuesta>) = Devoluciones.devueltoPorLinea(
        devoluciones.flatMap { d -> d.detalles.map { Triple(it.detalle_venta_id, it.cantidad, it.importe_centimos) } },
    )

    /**
     * Respuesta perdida: si el servidor ya registró NUESTRA solicitud, está en la lista. Se
     * reconoce porque el ID derivado (contenido + lo devuelto ANTES de ella) coincide. Así el
     * reintento devuelve ese resultado en vez de fallar por "cantidad excedida" o duplicar.
     */
    private fun yaRegistrada(
        base: VentaDevolvible, operacion: String, motivo: String,
        cantidadesPara: (Map<String, DevueltoLinea>) -> Map<String, Cantidades>,
        reembolsosPara: (Long) -> List<ReembolsoEntrada>,
    ): DevolucionRespuesta? {
        base.devoluciones.forEachIndexed { i, d ->
            val previasAntes = previasDe(base.devoluciones.take(i))
            val resultado = runCatching {
                val calculo = Devoluciones.calcular(base.lineas, previasAntes, cantidadesPara(previasAntes))
                val rembolsos = reembolsosPara(calculo.importeCentimos)
                Devoluciones.huella(operacion, base.venta.id, motivo, calculo.detalles, rembolsos, previasAntes)
            }.getOrNull() ?: return@forEachIndexed
            if (IdsDeterministas.devolucion(resultado, "id") == d.id) return d
        }
        return null
    }

    /** Devolución parcial o total por líneas. [reembolsos] debe sumar exactamente el importe calculado. */
    suspend fun devolver(
        ventaId: String,
        motivo: String,
        cantidades: Map<String, Cantidades>,
        reembolsos: (Long) -> List<ReembolsoEntrada>,
    ): DevolucionRespuesta {
        val base = cargar(ventaId)
        val limpio = motivoValido(motivo)
        yaRegistrada(base, "DEVOLUCION", limpio, { cantidades }, reembolsos)?.let { return it }
        if (!base.puedeDevolver) throw OperacionRechazada("VENTA_CERRADA", "La venta no admite más devoluciones.")
        val calculo = calcular { Devoluciones.calcular(base.lineas, base.previas, cantidades) }
        val rembolsos = reembolsos(calculo.importeCentimos)
        calcular { Devoluciones.validarReembolsos(calculo.importeCentimos, rembolsos) }
        val huella = Devoluciones.huella("DEVOLUCION", ventaId, limpio, calculo.detalles, rembolsos, base.previas)
        val cabeceras = cabeceras(huella)
        val respuesta = api.registrarDevolucion(
            ventaId,
            DevolucionAlta(id = IdsDeterministas.devolucion(huella, "id"), motivo = limpio, detalles = calculo.detalles, reembolsos = rembolsos),
            cabeceras,
        )
        return respuesta
    }

    /**
     * Anula una venta CONFIRMADA sin devoluciones previas: vuelven todas las unidades;
     * [danadas] indica cuántas de cada línea llegaron dañadas (no reingresan a stock).
     * Por defecto se reembolsa lo cobrado con los mismos métodos de pago.
     */
    suspend fun anular(
        ventaId: String,
        motivo: String,
        danadas: Map<String, Long> = emptyMap(),
        reembolsos: ((Long, VentaDevolvible) -> List<ReembolsoEntrada>)? = null,
    ): DevolucionRespuesta {
        val base = cargar(ventaId)
        val limpio = motivoValido(motivo)
        val reembolsarCon = { importe: Long, b: VentaDevolvible -> reembolsos?.invoke(importe, b) ?: reembolsoPorPagos(importe, b.pagos) }
        yaRegistrada(base, "ANULACION", limpio, { Devoluciones.cantidadesDeAnulacion(base.lineas, it, danadas) }, { reembolsarCon(it, base) })?.let { return it }
        if (base.venta.estado == "ANULADA" || base.venta.estado == "DEVUELTA_TOTAL") throw OperacionRechazada("VENTA_CERRADA", "La venta ya está cerrada.")
        if (base.venta.estado != "CONFIRMADA") {
            throw OperacionRechazada("VENTA_NO_ANULABLE", "Solo se anulan ventas confirmadas.")
        }
        if (!base.puedeAnular) {
            throw OperacionRechazada("DEVOLUCION_REQUERIDA", "Ya hay devoluciones parciales; completa la venta como devolución.")
        }
        val cantidades = calcular { Devoluciones.cantidadesDeAnulacion(base.lineas, base.previas, danadas) }
        val calculo = calcular { Devoluciones.calcular(base.lineas, base.previas, cantidades) }
        val rembolsos = reembolsarCon(calculo.importeCentimos, base)
        calcular { Devoluciones.validarReembolsos(calculo.importeCentimos, rembolsos) }
        val huella = Devoluciones.huella("ANULACION", ventaId, limpio, calculo.detalles, rembolsos, base.previas)
        val respuesta = api.anularVenta(
            ventaId,
            AnulacionAlta(id_anulacion = IdsDeterministas.devolucion(huella, "id"), motivo = limpio, detalles = calculo.detalles, reembolsos = rembolsos),
            cabeceras(huella),
        )
        // El grupo de cambios del servidor trae DEVUELTA_TOTAL antes de marcar la venta ANULADA: la respuesta REST manda.
        if (respuesta.estado_venta == "ANULADA") dao.cambiarEstadoVenta(ventaId, "ANULADA")
        return respuesta
    }

    /** Reembolso por los métodos de pago originales, en céntimos enteros (suma exacta del importe). */
    fun reembolsoPorPagos(importe: Long, pagos: List<PagoVentaEntidad>): List<ReembolsoEntrada> {
        if (importe == 0L) return emptyList()
        val porMetodo = pagos.groupBy { it.metodo }.mapValues { (_, l) -> l.sumOf { it.importeCentimos } }
        val total = porMetodo.values.sum()
        if (total == importe) return porMetodo.filterValues { it > 0 }.map { ReembolsoEntrada(it.key, it.value) }
        // Importe distinto de lo cobrado (p. ej. descuento ya prorrateado): todo al método principal.
        val principal = porMetodo.maxByOrNull { it.value }?.key ?: "EFECTIVO"
        return listOf(ReembolsoEntrada(principal, importe))
    }

    private suspend fun exigirAutoridad(): ControlAutoridad {
        val control = dao.estado()?.control()
        if (control == null || !control.puedeEscribir) {
            throw OperacionRechazada(
                "SIN_AUTORIDAD",
                "Las devoluciones y anulaciones se registran con conexión desde el equipo que tiene la autoridad.",
            )
        }
        return ControlAutoridad(control.epoca, requireNotNull(control.generacion))
    }

    private data class ControlAutoridad(val epoca: Long, val generacion: String)

    private suspend fun cabeceras(huella: String): CabecerasMutacion {
        val a = exigirAutoridad()
        return CabecerasMutacion(IdsDeterministas.devolucion(huella, "clave"), a.epoca, a.generacion)
    }

    private fun motivoValido(motivo: String): String {
        val limpio = motivo.trim()
        if (limpio.isEmpty()) throw OperacionRechazada("MOTIVO_REQUERIDO", "El motivo es obligatorio.")
        if (limpio.length > 2000) throw OperacionRechazada("MOTIVO_LARGO", "El motivo no puede superar 2000 caracteres.")
        return limpio
    }

    private inline fun <T> calcular(bloque: () -> T): T = try {
        bloque()
    } catch (e: Devoluciones.DevolucionInvalida) {
        throw OperacionRechazada(e.codigo, e.message ?: "Devolución inválida.")
    }
}
