package com.motostock.mobile.datos

import androidx.room.withTransaction
import com.motostock.mobile.dominio.Codigos
import com.motostock.mobile.dominio.ControlLocal
import com.motostock.mobile.dominio.EstadoLocal
import com.motostock.mobile.dominio.IdsDeterministas
import com.motostock.mobile.dominio.JsonCanonico
import com.motostock.mobile.dominio.ReglasVenta
import com.motostock.mobile.red.CategoriaAlta
import com.motostock.mobile.red.CodigoEntrada
import com.motostock.mobile.red.ConteoAlta
import com.motostock.mobile.red.ConteoCancelar
import com.motostock.mobile.red.ConteoConfirmar
import com.motostock.mobile.red.ConteoEditar
import com.motostock.mobile.red.DetalleConteoEntrada
import com.motostock.mobile.red.EntradaAlta
import com.motostock.mobile.red.JsonContrato
import com.motostock.mobile.red.LineaVenta
import com.motostock.mobile.red.PagoEntrada
import com.motostock.mobile.red.ProductoAlta
import com.motostock.mobile.red.ProductoCantidad
import com.motostock.mobile.red.VentaAlta
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Error de validación local mostrado tal cual al usuario (mensajes en español). */
class OperacionRechazada(val codigo: String, mensaje: String) : IllegalStateException(mensaje)

fun EstadoLocalEntidad.control(): ControlLocal = ControlLocal(
    estado = EstadoLocal.valueOf(estadoControl),
    epoca = epoca,
    generacion = generacion,
    transferenciaId = transferenciaId,
    ultimaSecuencia = ultimaSecuencia,
    motivo = motivoControl,
)

fun EstadoLocalEntidad.conControl(c: ControlLocal): EstadoLocalEntidad = copy(
    estadoControl = c.estado.name,
    epoca = c.epoca,
    generacion = c.generacion,
    transferenciaId = c.transferenciaId,
    ultimaSecuencia = c.ultimaSecuencia,
    motivoControl = c.motivo,
)

/**
 * Mutaciones offline del móvil con autoridad (docs/07 "Outbox y replay"): la entidad
 * local, el efecto en el stock proyectado, la secuencia/contadores consumidos y el
 * sobre inmutable de la cola se escriben en UNA transacción Room. Si algo falla no
 * queda nada a medias.
 */
class RepositorioLocal(
    private val db: BaseDatos,
    private val reloj: () -> Instant = { Instant.now() },
    private val nuevoId: () -> String = { UUID.randomUUID().toString() },
) {
    private val dao = db.dao()
    private val json = JsonContrato.json

    data class ItemVenta(val productoId: String, val cantidad: Long)

    data class ResultadoVenta(val ventaId: String, val codigoVenta: String, val total: Long, val vuelto: Long)

    suspend fun registrarVenta(
        items: List<ItemVenta>,
        descuento: Long,
        pagos: List<ReglasVenta.Pago>,
        confirmarTotalCero: Boolean = false,
    ): ResultadoVenta = db.withTransaction {
        val estado = estadoConAutoridad()
        val agrupados = items.groupBy { it.productoId }.map { (id, l) -> ItemVenta(id, l.sumOf { it.cantidad }) }
        val productos = dao.productosProyectados(agrupados.map { it.productoId }).associateBy { it.producto.id }
        val lineas = agrupados.map { item ->
            val p = productos[item.productoId] ?: throw OperacionRechazada("PRODUCTO_NO_EXISTE", "Producto no encontrado.")
            if (!p.producto.activo) throw OperacionRechazada("PRODUCTO_INACTIVO", "${p.producto.nombre} está inactivo.")
            ReglasVenta.Linea(item.productoId, item.cantidad, p.producto.precioVentaCentimos, p.stockProyectado)
        }
        val calculo = try {
            ReglasVenta.calcular(lineas, descuento, pagos, confirmarTotalCero)
        } catch (e: ReglasVenta.VentaInvalida) {
            throw OperacionRechazada(e.codigo, e.message ?: "Venta inválida.")
        }
        val prefijo = estado.prefijoCodigo ?: throw OperacionRechazada("SIN_PREFIJO", "Inicia sesión para obtener el prefijo del dispositivo.")
        val ventaId = nuevoId()
        val codigoVenta = Codigos.codigoVenta(prefijo, estado.contadorVenta + 1)
        val fecha = ahora()
        val alta = VentaAlta(
            id = ventaId,
            codigo_venta = codigoVenta,
            fecha = fecha,
            productos = lineas.map { l ->
                LineaVenta(l.productoId, l.cantidad, l.precioUnitario, productos.getValue(l.productoId).producto.version)
            },
            descuento_centimos = descuento,
            confirmar_total_cero = confirmarTotalCero && calculo.total == 0L,
            pagos = pagos.map { PagoEntrada(it.metodo, it.importe, it.recibido) },
        )
        val opId = encolar(
            estado = estado.copy(contadorVenta = estado.contadorVenta + 1),
            tipo = "REGISTRAR_VENTA",
            contenido = alta,
            serializer = VentaAlta.serializer(),
            efectos = lineas.associate { it.productoId to -it.cantidad },
            marcador = "venta" to ventaId,
        )
        dao.guardarVenta(
            VentaEntidad(
                id = ventaId,
                codigoVenta = codigoVenta,
                fecha = fecha,
                estado = "CONFIRMADA",
                subtotalCentimos = calculo.subtotal,
                descuentoCentimos = descuento,
                totalCentimos = calculo.total,
                nombreNegocio = estado.nombreNegocio,
                origenLocal = true,
                operacionId = opId,
            ),
        )
        dao.guardarDetallesVenta(
            lineas.mapIndexed { i, l ->
                val p = productos.getValue(l.productoId).producto
                DetalleVentaEntidad(
                    id = nuevoId(),
                    ventaId = ventaId,
                    productoId = l.productoId,
                    nombreProducto = p.nombre,
                    codigoProducto = p.codigoInterno,
                    cantidad = l.cantidad,
                    precioUnitarioCentimos = l.precioUnitario,
                    subtotalCentimos = calculo.subtotales[i],
                    descuentoAsignadoCentimos = calculo.descuentosPorLinea[i],
                    totalCentimos = calculo.subtotales[i] - calculo.descuentosPorLinea[i],
                )
            },
        )
        dao.guardarPagosVenta(
            pagos.map {
                PagoVentaEntidad(
                    id = nuevoId(),
                    ventaId = ventaId,
                    metodo = it.metodo,
                    importeCentimos = it.importe,
                    recibidoCentimos = it.recibido,
                    vueltoCentimos = it.recibido?.let { r -> r - it.importe },
                )
            },
        )
        ResultadoVenta(ventaId, codigoVenta, calculo.total, calculo.vuelto)
    }

    suspend fun registrarEntrada(items: List<ItemVenta>, proveedor: String?, motivo: String?): String = db.withTransaction {
        val estado = estadoConAutoridad()
        val agrupados = items.groupBy { it.productoId }.map { (id, l) -> ProductoCantidad(id, l.sumOf { it.cantidad }) }
        if (agrupados.isEmpty()) throw OperacionRechazada("SIN_PRODUCTOS", "Agrega al menos un producto.")
        agrupados.forEach {
            if (it.cantidad <= 0) throw OperacionRechazada("CANTIDAD_INVALIDA", "La cantidad debe ser mayor que cero.")
            dao.producto(it.producto_id) ?: throw OperacionRechazada("PRODUCTO_NO_EXISTE", "Producto no encontrado.")
        }
        val id = nuevoId()
        val alta = EntradaAlta(id = id, proveedor = proveedor?.trim()?.ifEmpty { null }, motivo = motivo?.trim()?.ifEmpty { null }, productos = agrupados, fecha = ahora())
        encolar(estado, "ENTRADA", alta, EntradaAlta.serializer(), agrupados.associate { it.producto_id to it.cantidad }, "operacion_inventario" to id)
        id
    }

    suspend fun crearCategoria(nombre: String, descripcion: String?): String = db.withTransaction {
        val estado = estadoConAutoridad()
        val limpio = nombre.trim()
        if (limpio.isEmpty() || limpio.length > 100) throw OperacionRechazada("NOMBRE_INVALIDO", "El nombre debe tener entre 1 y 100 caracteres.")
        val id = nuevoId()
        val alta = CategoriaAlta(id, limpio, descripcion?.trim()?.ifEmpty { null })
        encolar(estado, "CREAR_CATEGORIA", alta, CategoriaAlta.serializer(), emptyMap(), "categoria" to id)
        dao.guardarCategoria(CategoriaEntidad(id, limpio, alta.descripcion, activo = true, version = 1, origenLocal = true))
        id
    }

    data class CodigoNuevo(val codigo: String, val formato: String)

    suspend fun crearProducto(
        categoriaId: String,
        nombre: String,
        marca: String?,
        numeroParte: String?,
        descripcion: String?,
        precioCentimos: Long,
        stockInicial: Long,
        stockMinimo: Long?,
        codigosFabrica: List<CodigoNuevo>,
    ): String = db.withTransaction {
        val estado = estadoConAutoridad()
        val limpio = nombre.trim()
        if (limpio.isEmpty() || limpio.length > 200) throw OperacionRechazada("NOMBRE_INVALIDO", "El nombre debe tener entre 1 y 200 caracteres.")
        if (precioCentimos <= 0 || precioCentimos > 999_999_999_999L) throw OperacionRechazada("PRECIO_INVALIDO", "El precio debe ser mayor que cero.")
        if (stockInicial < 0) throw OperacionRechazada("STOCK_INVALIDO", "El stock inicial no puede ser negativo.")
        if (stockMinimo != null && stockMinimo < 0) throw OperacionRechazada("STOCK_INVALIDO", "El stock mínimo no puede ser negativo.")
        val prefijo = estado.prefijoCodigo ?: throw OperacionRechazada("SIN_PREFIJO", "Inicia sesión para obtener el prefijo del dispositivo.")
        val vistos = mutableSetOf<String>()
        val fabrica = codigosFabrica.map { c ->
            val codigo = Codigos.limpiarTransporte(c.codigo)
            Codigos.validar(codigo, c.formato)?.let { throw OperacionRechazada("CODIGO_INVALIDO", "Código $codigo: $it") }
            val variantes = Codigos.variantesEquivalentes(codigo)
            if (variantes.any { it in vistos } || dao.contarCodigos(variantes) > 0) {
                throw OperacionRechazada("CODIGO_DUPLICADO", "El código $codigo ya está asociado a otro producto.")
            }
            vistos += variantes
            CodigoEntrada(nuevoId(), codigo, c.formato)
        }
        val id = nuevoId()
        val codigoInterno = Codigos.codigoInternoProducto(prefijo, estado.contadorProducto + 1)
        val barraInterna = CodigoEntrada(nuevoId(), codigoInterno, "CODE_128")
        val alta = ProductoAlta(
            id = id,
            categoria_id = categoriaId,
            nombre = limpio,
            marca = marca?.trim()?.ifEmpty { null },
            numero_parte = numeroParte?.trim()?.ifEmpty { null },
            descripcion = descripcion?.trim()?.ifEmpty { null },
            precio_venta_centimos = precioCentimos,
            stock_inicial = stockInicial,
            stock_minimo = stockMinimo,
            codigo_interno = codigoInterno,
            codigos_fabrica = fabrica,
            codigo_interno_barra = barraInterna,
        )
        encolar(
            estado.copy(contadorProducto = estado.contadorProducto + 1),
            "CREAR_PRODUCTO", alta, ProductoAlta.serializer(), emptyMap(), "producto" to id,
        )
        // El producto nuevo no tiene base central: su stock inicial es su propio estado
        // local hasta que el pull traiga el snapshot del servidor (mismo ID).
        dao.guardarProducto(
            ProductoEntidad(
                id = id, categoriaId = categoriaId, codigoInterno = codigoInterno, nombre = limpio,
                marca = alta.marca, numeroParte = alta.numero_parte, descripcion = alta.descripcion,
                precioVentaCentimos = precioCentimos, stockBase = stockInicial, stockMinimo = stockMinimo,
                activo = true, version = 1, versionStock = 1, origenLocal = true,
            ),
        )
        dao.guardarCodigos(
            fabrica.map { CodigoEntidad(it.id, id, it.codigo, "FABRICA", it.formato, true, 1) } +
                CodigoEntidad(barraInterna.id, id, codigoInterno, "INTERNO", "CODE_128", true, 1),
        )
        id
    }

    // ---------- Conteos ----------
    suspend fun iniciarConteo(tipo: String, productoIds: List<String>): String = db.withTransaction {
        val estado = estadoConAutoridad()
        require(tipo == "GENERAL" || tipo == "PARCIAL")
        val productos = if (tipo == "GENERAL") dao.productosActivos() else dao.productosProyectados(productoIds.distinct())
        if (tipo == "PARCIAL" && productos.isEmpty()) throw OperacionRechazada("PRODUCTOS_REQUERIDOS", "Un conteo parcial requiere productos.")
        val id = nuevoId()
        val fecha = ahora()
        val alta = ConteoAlta(id, tipo, if (tipo == "PARCIAL") productoIds.distinct() else emptyList(), fecha)
        encolar(estado, "INICIAR_CONTEO", alta, ConteoAlta.serializer(), emptyMap(), "conteo" to id)
        dao.guardarConteo(ConteoEntidad(id, tipo, "EN_CURSO", fecha, version = 1, origenLocal = true))
        dao.guardarDetallesConteo(
            productos.map { DetalleConteoEntidad(id, it.producto.id, it.stockProyectado, null, it.versionStockProyectada, null) },
        )
        id
    }

    suspend fun registrarCuenta(conteoId: String, productoId: String, cantidad: Long?, observacion: String?) = db.withTransaction {
        val estado = estadoConAutoridad()
        val conteo = conteoAbierto(conteoId)
        if (cantidad != null && cantidad < 0) throw OperacionRechazada("CANTIDAD_INVALIDA", "La cantidad contada no puede ser negativa.")
        val detalle = dao.detallesConteo(conteoId).firstOrNull { it.productoId == productoId }
            ?: throw OperacionRechazada("DETALLE_NO_EXISTE", "El producto no pertenece al conteo.")
        val contenido = ConteoEditar(conteoId, conteo.version, listOf(DetalleConteoEntrada(productoId, cantidad, observacion?.ifBlank { null })))
        encolar(estado, "EDITAR_CONTEO", contenido, ConteoEditar.serializer(), emptyMap(), null)
        // Igual que el servidor (H-22): contar fija la base vigente del producto.
        val proyectado = dao.productoProyectado(productoId)
        dao.guardarDetallesConteo(
            listOf(
                detalle.copy(
                    cantidadContada = cantidad,
                    observacion = observacion?.ifBlank { null },
                    stockEsperado = if (cantidad != null && proyectado != null) proyectado.stockProyectado else detalle.stockEsperado,
                    versionStock = if (cantidad != null && proyectado != null) proyectado.versionStockProyectada else detalle.versionStock,
                ),
            ),
        )
        dao.guardarConteo(conteo.copy(version = conteo.version + 1))
    }

    suspend fun confirmarConteo(conteoId: String, motivo: String, aceptarNoContados: Boolean) = db.withTransaction {
        val estado = estadoConAutoridad()
        val conteo = conteoAbierto(conteoId)
        if (motivo.isBlank()) throw OperacionRechazada("MOTIVO_REQUERIDO", "Indica el motivo del ajuste.")
        val detalles = dao.detallesConteo(conteoId)
        if (!aceptarNoContados && detalles.any { it.cantidadContada == null }) {
            throw OperacionRechazada("PRODUCTOS_NO_CONTADOS", "Hay productos sin contar; confirma que deseas omitirlos.")
        }
        val efectos = mutableMapOf<String, Long>()
        for (d in detalles) {
            val contada = d.cantidadContada ?: continue
            val p = dao.productoProyectado(d.productoId) ?: continue
            if (p.versionStockProyectada != d.versionStock) {
                throw OperacionRechazada("VERSION_STOCK_OBSOLETA", "El stock de ${p.producto.nombre} cambió después de contarlo; vuelve a contarlo.")
            }
            val delta = contada - d.stockEsperado
            if (delta != 0L) efectos[d.productoId] = delta
        }
        val contenido = ConteoConfirmar(conteoId, conteo.version, motivo.trim(), aceptarNoContados)
        // El ajuste tiene ID determinista: si el pull lo trae antes que el recibo,
        // el marcador retira el efecto pendiente y el stock no se cuenta dos veces.
        val marcador = if (efectos.isEmpty()) null else "operacion_inventario" to IdsDeterministas.ajusteDeConteo(conteoId)
        encolar(estado, "CONFIRMAR_CONTEO", contenido, ConteoConfirmar.serializer(), efectos, marcador)
        dao.guardarConteo(conteo.copy(estado = "CONFIRMADO", version = conteo.version + 1))
    }

    suspend fun cancelarConteo(conteoId: String) = db.withTransaction {
        val estado = estadoConAutoridad()
        val conteo = conteoAbierto(conteoId)
        encolar(estado, "CANCELAR_CONTEO", ConteoCancelar(conteoId, conteo.version), ConteoCancelar.serializer(), emptyMap(), null)
        dao.guardarConteo(conteo.copy(estado = "CANCELADO", version = conteo.version + 1))
    }

    // ---------------------------------------------------------------------------------
    private suspend fun conteoAbierto(id: String): ConteoEntidad {
        val c = dao.conteo(id) ?: throw OperacionRechazada("CONTEO_NO_EXISTE", "Conteo no encontrado.")
        if (c.estado != "EN_CURSO") throw OperacionRechazada("CONTEO_CERRADO", "El conteo ya no está en curso.")
        return c
    }

    private suspend fun estadoConAutoridad(): EstadoLocalEntidad {
        val estado = dao.estado() ?: throw OperacionRechazada("SIN_SESION", "Inicia sesión primero.")
        val control = estado.control()
        if (!control.puedeEscribir) {
            val mensaje = when (control.estado) {
                EstadoLocal.CONGELADO -> "Transferencia en curso: el registro está congelado."
                EstadoLocal.LIBERADO -> "La autoridad fue liberada a otro equipo."
                EstadoLocal.ACTIVACION_PENDIENTE -> "Activación pendiente de confirmación del servidor."
                else -> "Este dispositivo no tiene autoridad para registrar operaciones."
            }
            throw OperacionRechazada("SIN_AUTORIDAD", mensaje)
        }
        return estado
    }

    /**
     * Consume la siguiente secuencia de la época, guarda el estado (contadores incluidos)
     * y el sobre inmutable con su hash y efectos de stock. Debe llamarse dentro de la
     * transacción del llamador.
     */
    private suspend fun <T> encolar(
        estado: EstadoLocalEntidad,
        tipo: String,
        contenido: T,
        serializer: KSerializer<T>,
        efectos: Map<String, Long>,
        marcador: Pair<String, String>?,
    ): String {
        val control = estado.control().consumirSecuencia()
        val cuerpo = json.encodeToJsonElement(serializer, contenido).jsonObject
        val id = nuevoId()
        dao.insertarOperacion(
            OperacionEntidad(
                id = id,
                tipo = tipo,
                epoca = control.epoca,
                secuenciaLocal = control.ultimaSecuencia,
                generacion = requireNotNull(control.generacion),
                fechaDispositivo = ahora(),
                contenido = JsonCanonico.serializar(cuerpo),
                hash = JsonCanonico.hashOperacion(tipo, cuerpo, control.epoca),
                marcadorEntidad = marcador?.first,
                marcadorId = marcador?.second,
                creadaEnMs = reloj().toEpochMilli(),
            ),
        )
        val noNulos = efectos.filterValues { it != 0L }
        if (noNulos.isNotEmpty()) dao.insertarEfectos(noNulos.map { (p, d) -> EfectoPendienteEntidad(id, p, d) })
        dao.guardarEstado(estado.conControl(control))
        return id
    }

    private fun ahora(): String = reloj().truncatedTo(ChronoUnit.SECONDS).toString()
}
