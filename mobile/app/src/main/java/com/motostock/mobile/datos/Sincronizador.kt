package com.motostock.mobile.datos

import androidx.room.withTransaction
import com.motostock.mobile.dominio.ControlCentral
import com.motostock.mobile.dominio.ControlLocal
import com.motostock.mobile.dominio.EstadoLocal
import com.motostock.mobile.dominio.JsonCanonico
import com.motostock.mobile.red.ApiError
import com.motostock.mobile.red.ApiMotoStock
import com.motostock.mobile.red.BootstrapRespuesta
import com.motostock.mobile.red.CambioRespuesta
import com.motostock.mobile.red.CategoriaRespuesta
import com.motostock.mobile.red.CodigoRespuesta
import com.motostock.mobile.red.ConfiguracionRespuesta
import com.motostock.mobile.red.ConteoRespuesta
import com.motostock.mobile.red.ControlActivate
import com.motostock.mobile.red.ControlActivateInicial
import com.motostock.mobile.red.ControlCancel
import com.motostock.mobile.red.ControlRelease
import com.motostock.mobile.red.ControlRequest
import com.motostock.mobile.red.ControlRespuesta
import com.motostock.mobile.red.DispositivoEntrada
import com.motostock.mobile.red.JsonContrato
import com.motostock.mobile.red.LoginEntrada
import com.motostock.mobile.red.OperacionPush
import com.motostock.mobile.red.ProductoRespuesta
import com.motostock.mobile.red.PushEntrada
import com.motostock.mobile.red.ResolucionEntrada
import com.motostock.mobile.red.ResultadoOperacion
import com.motostock.mobile.red.SesionRespuesta
import com.motostock.mobile.red.VentaRespuesta
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Códigos NO_PROCESADA por fencing: la operación queda en cola como "de otra época". */
val CODIGOS_FENCING = setOf("SIN_AUTORIDAD", "CONTROL_VERSION_OBSOLETA", "TRANSFERENCIA_EN_CURSO", "GENERACION_OBSOLETA")

fun ControlRespuesta.central(): ControlCentral = ControlCentral(
    estado = estado,
    dispositivoAutorizadoId = dispositivo_autorizado_id,
    versionControl = version_control,
    generacionServidor = generacion_servidor,
    ultimoCursor = ultimo_cursor,
    transferenciaId = transferencia?.transferencia_id,
    etapa = transferencia?.etapa,
    origenId = transferencia?.origen_id,
    destinoId = transferencia?.destino_id,
    cursorRequerido = transferencia?.cursor_requerido,
)

/**
 * Motor de sincronización y autoridad (docs/07). Un único "drainer": todas las fases
 * corren bajo [candado], así el worker en segundo plano y las acciones de UI no
 * envían la cola a la vez. Nunca borra operaciones ni conflictos.
 */
class Sincronizador(
    private val db: BaseDatos,
    private val api: ApiMotoStock,
    private val reloj: () -> Instant = { Instant.now() },
    private val tamanoLote: Int = 50,
) {
    private val dao = db.dao()
    private val json = JsonContrato.json
    private val candado = Mutex()

    class SyncError(val codigo: String, mensaje: String) : IllegalStateException(mensaje)

    data class Resumen(val enviadas: Int, val gruposAplicados: Int, val detenidaPor: String?)

    // ------------------------------------------------------------------ sesión
    suspend fun iniciarSesion(usuario: String, password: String, nombreDispositivo: String): SesionRespuesta = candado.withLock {
        val previo = dao.estado() ?: EstadoLocalEntidad()
        val sesion = api.login(
            LoginEntrada(usuario, password, DispositivoEntrada(id = previo.dispositivoId, tipo = "MOBILE", nombre = nombreDispositivo)),
        )
        db.withTransaction {
            val actual = dao.estado() ?: EstadoLocalEntidad()
            dao.guardarEstado(
                actual.copy(
                    dispositivoId = sesion.dispositivo.id,
                    nombreDispositivo = sesion.dispositivo.nombre,
                    prefijoCodigo = sesion.dispositivo.prefijo_codigo,
                    // Nunca retroceder: un código ya emitido offline no se reutiliza.
                    contadorProducto = maxOf(actual.contadorProducto, sesion.dispositivo.contador_producto),
                    contadorVenta = maxOf(actual.contadorVenta, sesion.dispositivo.contador_venta),
                    nombreUsuario = sesion.usuario.nombre_usuario,
                    debeCambiarPassword = sesion.usuario.debe_cambiar_password,
                ),
            )
        }
        sesion
    }

    /** docs/05: logout bloqueado con pendientes locales; el servidor además lo bloquea con autoridad. */
    suspend fun cerrarSesion() = candado.withLock {
        // Incluye ACK_RECIBIDO: con recibo pero aún no integradas en B también bloquean (RN-75).
        val pendientes = dao.contarNoSincronizadas()
        if (pendientes > 0) {
            throw SyncError("PENDIENTES_SINCRONIZACION", "Hay $pendientes operaciones sin sincronizar; no se puede cerrar sesión.")
        }
        val control = dao.estado()?.control() ?: ControlLocal()
        if (control.estado == EstadoLocal.ACTIVO || control.estado == EstadoLocal.CONGELADO) {
            throw SyncError("CONTROL_ACTIVO", "Este equipo tiene la autoridad; transfiérela antes de cerrar sesión.")
        }
        api.logout()
    }

    // ------------------------------------------------------------------ ciclo completo
    /**
     * Ciclo: bootstrap (si falta) → estado de control → conflictos resueltos → push
     * ordenado → pull → pasos de transferencia pendientes. Lanza [ApiError] transitorio
     * para que el worker reintente con backoff (mismo ID de operación).
     */
    suspend fun sincronizar(): Resumen = candado.withLock {
        try {
            val resumen = cicloSinCandado()
            marcarSync(null)
            resumen
        } catch (e: Exception) {
            marcarSync(e.message ?: e.javaClass.simpleName)
            throw e
        }
    }

    private suspend fun cicloSinCandado(): Resumen {
        asegurarBootstrap()
        var central = reconciliarControl()
        revisarConflictosResueltos(central)
        val push = enviarPendientes()
        val grupos = traerCambios()
        central = reconciliarControl()
        avanzarTransferencias(central)
        return Resumen(push.first, grupos, push.second)
    }

    private suspend fun marcarSync(error: String?) {
        db.withTransaction {
            val e = dao.estado() ?: return@withTransaction
            dao.guardarEstado(if (error == null) e.copy(ultimaSyncMs = reloj().toEpochMilli(), ultimoErrorSync = null) else e.copy(ultimoErrorSync = error))
        }
    }

    // ------------------------------------------------------------------ bootstrap
    private suspend fun asegurarBootstrap() {
        val estado = dao.estado() ?: EstadoLocalEntidad()
        if (estado.bootstrapAplicado) return
        // docs/07: no descargar un bootstrap destructivo si quedan operaciones pendientes.
        if (dao.contarNoSincronizadas() > 0) {
            throw SyncError("PENDIENTES_SIN_BASE", "Hay operaciones locales sin base sincronizada; no se reemplaza la base.")
        }
        aplicarBootstrap(api.bootstrap())
    }

    suspend fun aplicarBootstrap(b: BootstrapRespuesta) {
        db.withTransaction {
            dao.borrarTodosDetallesVenta(); dao.borrarTodosPagosVenta(); dao.borrarVentas()
            dao.borrarTodosDetallesConteo(); dao.borrarConteos()
            dao.borrarCodigos(); dao.borrarProductos(); dao.borrarCategorias()
            b.categorias.forEach { aplicarCategoria(it) }
            b.productos.forEach { aplicarProducto(it) }
            b.ventas_ultimos_30_dias.forEach { aplicarVenta(it) }
            b.conteos_abiertos.forEach { aplicarConteo(it) }
            val e = dao.estado() ?: EstadoLocalEntidad()
            dao.guardarEstado(e.copy(cursor = b.cursor, bootstrapAplicado = true, nombreNegocio = b.configuracion.nombre_negocio))
        }
    }

    // ------------------------------------------------------------------ control
    private suspend fun reconciliarControl(): ControlCentral {
        val central = api.estadoControl().central()
        db.withTransaction {
            val e = dao.estado() ?: EstadoLocalEntidad()
            val yo = e.dispositivoId ?: return@withTransaction
            val nuevo = e.control().reconciliar(central, yo)
            if (nuevo != e.control()) dao.guardarEstado(e.conControl(nuevo))
        }
        return central
    }

    /** ADR-0006: primera autoridad explícita, tras aplicar el bootstrap completo. */
    suspend fun activarInicial(): ControlLocal = candado.withLock {
        asegurarBootstrap()
        traerCambios()
        val central = api.estadoControl().central()
        if (central.estado != "UNASSIGNED") throw SyncError("CONTROL_YA_ASIGNADO", "El control ya está asignado; usa una transferencia.")
        prepararActivacion(null, central)
        confirmarActivacion(central)
    }

    /** PC→móvil: el móvil solicita la autoridad para sí mismo. */
    suspend fun solicitarAutoridad(): ControlLocal = candado.withLock {
        val e = dao.estado() ?: throw SyncError("SIN_SESION", "Inicia sesión primero.")
        val yo = e.dispositivoId ?: throw SyncError("SIN_SESION", "Inicia sesión primero.")
        val central = api.estadoControl().central()
        val solicitud = if (central.estado == "TRANSFERRING" && central.destinoId == yo) {
            central
        } else {
            api.solicitar(ControlRequest(UUID.randomUUID().toString(), yo, central.versionControl, central.generacionServidor)).central()
        }
        activarComoDestino(solicitud)
        dao.estado()!!.control()
    }

    /** Móvil→PC: solicita ceder la autoridad a una PC; luego congela, drena y libera. */
    suspend fun cederAutoridad(destinoPcId: String): ControlLocal = candado.withLock {
        val e = dao.estado() ?: throw SyncError("SIN_SESION", "Inicia sesión primero.")
        val control = e.control()
        if (control.estado != EstadoLocal.ACTIVO) throw SyncError("SIN_AUTORIDAD", "Este equipo no tiene la autoridad.")
        val respuesta = api.solicitar(
            ControlRequest(UUID.randomUUID().toString(), destinoPcId, control.epoca, requireNotNull(control.generacion)),
        ).central()
        val yo = requireNotNull(e.dispositivoId)
        db.withTransaction {
            val actual = dao.estado()!!
            dao.guardarEstado(actual.conControl(actual.control().reconciliar(respuesta, yo)))
        }
        avanzarTransferencias(respuesta)
        dao.estado()!!.control()
    }

    /** Cancelación segura en DRENANDO_MOVIL (ADR-0003 B): solo sin operaciones de la época sin recibo. */
    suspend fun cancelarTransferencia(motivo: String): ControlLocal = candado.withLock {
        val e = dao.estado() ?: throw SyncError("SIN_SESION", "Inicia sesión primero.")
        val control = e.control()
        // También desde LIBERADO si el servidor sigue en DRENANDO_MOVIL (release no aceptado):
        // la cancelación emite una época nueva, no reutiliza el permiso anterior.
        if (control.estado != EstadoLocal.CONGELADO && control.estado != EstadoLocal.LIBERADO) {
            throw SyncError("CANCELACION_NO_SEGURA", "Solo se cancela una transferencia del móvil en drenaje.")
        }
        enviarPendientes()
        if (dao.contarSinReciboDeEpoca(control.epoca) > 0) {
            throw SyncError("PENDIENTES_SINCRONIZACION", "Primero sincroniza las operaciones de esta época; al cancelar cambia la época.")
        }
        val central = api.estadoControl().central()
        if (central.etapa != "DRENANDO_MOVIL" || central.transferenciaId != control.transferenciaId) {
            throw SyncError("CANCELACION_NO_SEGURA", "La transferencia ya no está en drenaje; complétala en la PC.")
        }
        val respuesta = api.cancelar(
            ControlCancel(requireNotNull(control.transferenciaId), central.versionControl, central.generacionServidor, motivo.ifBlank { "Cancelada desde el móvil" }),
        ).central()
        db.withTransaction {
            val actual = dao.estado()!!
            dao.guardarEstado(actual.conControl(actual.control().activacionConfirmada(respuesta)))
        }
        dao.estado()!!.control()
    }

    private suspend fun avanzarTransferencias(central: ControlCentral) {
        val e = dao.estado() ?: return
        val yo = e.dispositivoId ?: return
        val control = e.control()
        when {
            control.estado == EstadoLocal.ACTIVACION_PENDIENTE && control.transferenciaId == null &&
                central.estado == "UNASSIGNED" -> confirmarActivacion(central)
            control.estado == EstadoLocal.ACTIVACION_PENDIENTE && central.estado == "TRANSFERRING" &&
                central.destinoId == yo -> activarComoDestino(central)
            control.estado == EstadoLocal.SIN_PERMISO && central.estado == "TRANSFERRING" &&
                central.destinoId == yo && central.etapa == "PREPARANDO_DESTINO" -> activarComoDestino(central)
            (control.estado == EstadoLocal.CONGELADO || control.estado == EstadoLocal.LIBERADO) &&
                central.estado == "TRANSFERRING" && central.origenId == yo && central.etapa == "DRENANDO_MOVIL" &&
                central.transferenciaId == control.transferenciaId -> drenarYLiberar(central)
        }
    }

    private suspend fun prepararActivacion(transferencia: String?, central: ControlCentral) {
        db.withTransaction {
            val e = dao.estado()!!
            dao.guardarEstado(e.conControl(e.control().prepararActivacion(transferencia, central.versionControl, central.generacionServidor)))
        }
    }

    /** activate-inicial con la época/generación preparadas; solo se escribe ACTIVO tras confirmación. */
    private suspend fun confirmarActivacion(central: ControlCentral): ControlLocal {
        val e = dao.estado()!!
        val control = e.control()
        val respuesta = api.activarInicial(
            ControlActivateInicial(control.epoca, requireNotNull(control.generacion), maxOf(e.cursor, 0)),
        ).central()
        return confirmar(respuesta)
    }

    /** PC→móvil paso 3: pull hasta cursor requerido, ACTIVACION_PENDIENTE durable, activate. */
    private suspend fun activarComoDestino(central: ControlCentral) {
        val transferencia = requireNotNull(central.transferenciaId)
        if (central.etapa != "PREPARANDO_DESTINO") {
            throw SyncError("ETAPA_NO_ACTIVABLE", "La transferencia no está lista para activar (etapa ${central.etapa}).")
        }
        traerCambios()
        val requerido = central.cursorRequerido ?: 0
        val cursor = dao.estado()!!.cursor
        if (cursor < requerido) throw SyncError("CURSOR_INSUFICIENTE", "Aún faltan cambios por descargar.")
        val actual = dao.estado()!!.control()
        if (actual.estado != EstadoLocal.ACTIVACION_PENDIENTE || actual.transferenciaId != transferencia) {
            prepararActivacion(transferencia, central)
        }
        val preparado = dao.estado()!!.control()
        val respuesta = api.activar(
            ControlActivate(transferencia, preparado.epoca, requireNotNull(preparado.generacion), cursor),
        ).central()
        confirmar(respuesta)
    }

    private suspend fun confirmar(respuesta: ControlCentral): ControlLocal {
        val e = dao.estado()!!
        if (respuesta.estado != "MOBILE_ACTIVE" || respuesta.dispositivoAutorizadoId != e.dispositivoId) {
            throw SyncError("ACTIVACION_NO_CONFIRMADA", "El servidor no confirmó la autoridad para este equipo.")
        }
        val nuevo = e.control().activacionConfirmada(respuesta)
        db.withTransaction { dao.guardarEstado(dao.estado()!!.conControl(nuevo)) }
        return nuevo
    }

    /** Móvil→PC pasos 2-3: drenar la época, verificar recibos, marcar LIBERADO y enviar release. */
    private suspend fun drenarYLiberar(central: ControlCentral) {
        var control = dao.estado()!!.control()
        if (control.estado == EstadoLocal.CONGELADO) {
            enviarPendientes()
            traerCambios()
            if (dao.enConflicto().isNotEmpty()) return
            if (dao.contarSinReciboDeEpoca(control.epoca) > 0) return
            db.withTransaction {
                val e = dao.estado()!!
                dao.guardarEstado(e.conControl(e.control().liberar()))
            }
            control = dao.estado()!!.control()
        }
        val e = dao.estado()!!
        val secuenciaFinal = maxOf(control.ultimaSecuencia, dao.maxSecuenciaDeEpoca(control.epoca))
        api.liberar(
            ControlRelease(
                transferencia_id = requireNotNull(control.transferenciaId),
                version_control = central.versionControl,
                generacion_servidor = central.generacionServidor,
                secuencia_final = secuenciaFinal,
                cursor_aplicado = e.cursor,
                sin_pendientes = true,
            ),
        )
    }

    // ------------------------------------------------------------------ push
    /**
     * Envía la cola en orden (época, secuencia); se detiene en el primer CONFLICTO o
     * ERROR permanente. Devuelve (enviadas, código que detuvo el envío).
     */
    suspend fun enviarPendientes(): Pair<Int, String?> {
        var enviadas = 0
        while (true) {
            val control = dao.estado()?.control() ?: return enviadas to null
            val cola = colaDeLaEpoca(control)
            val bloqueo = cola.firstOrNull { it.estado == EstadoOperacion.CONFLICTO || it.estado == EstadoOperacion.ERROR }
            if (bloqueo != null && bloqueo == cola.first()) return enviadas to (bloqueo.errorCodigo ?: bloqueo.estado)
            val lote = cola.takeWhile { it.estado == EstadoOperacion.PENDIENTE || it.estado == EstadoOperacion.ENVIANDO }.take(tamanoLote)
            if (lote.isEmpty()) return enviadas to bloqueo?.let { it.errorCodigo ?: it.estado }
            db.withTransaction {
                lote.forEach { dao.actualizarOperacion(it.copy(estado = EstadoOperacion.ENVIANDO, intentos = it.intentos + 1)) }
            }
            val respuesta = api.push(PushEntrada(lote.map { it.aPush() }))
            var detener: String? = null
            db.withTransaction {
                val cursorLocal = dao.estado()?.cursor ?: 0
                for (r in respuesta.resultados) {
                    val op = dao.operacion(r.id) ?: continue
                    val codigo = aplicarResultado(op, r, cursorLocal)
                    if (codigo != null && detener == null) detener = codigo
                }
            }
            // Lo que el servidor no devolvió no se procesó: vuelve a PENDIENTE (no queda "enviando").
            val respondidas = respuesta.resultados.map { it.id }.toSet()
            db.withTransaction {
                lote.filter { it.id !in respondidas }.forEach {
                    val actual = dao.operacion(it.id)
                    if (actual?.estado == EstadoOperacion.ENVIANDO) dao.actualizarOperacion(actual.copy(estado = EstadoOperacion.PENDIENTE))
                }
            }
            enviadas += lote.size
            if (detener != null) return enviadas to detener
        }
    }

    /**
     * Solo se envía la cola de la época/generación local vigente. Las operaciones de
     * otra época quedan en la cola, visibles y sin borrar, marcadas para revisión
     * (no bloquean ni se reetiquetan con otra época: el hash incluye la época).
     */
    private suspend fun colaDeLaEpoca(control: ControlLocal): List<OperacionEntidad> {
        val (vigentes, otras) = dao.noSincronizadasEnOrden().partition {
            it.epoca == control.epoca && it.generacion == control.generacion
        }
        otras.filter { it.errorCodigo != ERROR_EPOCA_ANTERIOR && it.estado != EstadoOperacion.CONFLICTO }.forEach {
            dao.actualizarOperacion(
                it.copy(errorCodigo = ERROR_EPOCA_ANTERIOR, errorMensaje = "Pendiente de otra época (${it.epoca}); requiere revisión manual."),
            )
        }
        return vigentes
    }

    private suspend fun aplicarResultado(op: OperacionEntidad, r: ResultadoOperacion, cursorLocal: Long): String? {
        val error = r.error
        return when (r.estado) {
            "PROCESADA" -> {
                val integrada = r.cursor_final <= cursorLocal
                if (integrada) dao.retirarEfectos(op.id)
                dao.actualizarOperacion(
                    op.copy(
                        estado = if (integrada) EstadoOperacion.SINCRONIZADA else EstadoOperacion.ACK_RECIBIDO,
                        recibo = r.resultado?.toString(),
                        cursorRecibo = r.cursor_final,
                        errorCodigo = null,
                        errorMensaje = null,
                    ),
                )
                null
            }
            "CONFLICTO" -> {
                dao.actualizarOperacion(op.copy(estado = EstadoOperacion.CONFLICTO, errorCodigo = error?.codigo, errorMensaje = error?.mensaje))
                error?.codigo ?: "CONFLICTO"
            }
            "RECHAZADA" -> {
                dao.actualizarOperacion(op.copy(estado = EstadoOperacion.ERROR, errorCodigo = error?.codigo, errorMensaje = error?.mensaje))
                error?.codigo ?: "RECHAZADA"
            }
            else -> { // NO_PROCESADA: sigue pendiente, mismo ID y contenido.
                val codigo = error?.codigo ?: "NO_PROCESADA"
                val mensaje = if (codigo in CODIGOS_FENCING) {
                    "Pendiente de otra época: ${error?.mensaje ?: codigo}"
                } else {
                    error?.mensaje
                }
                dao.actualizarOperacion(op.copy(estado = EstadoOperacion.PENDIENTE, errorCodigo = codigo, errorMensaje = mensaje))
                codigo
            }
        }
    }

    private fun OperacionEntidad.aPush() = OperacionPush(
        id = id,
        tipo = tipo,
        secuencia_local = secuenciaLocal,
        version_control = epoca,
        generacion_servidor = generacion,
        fecha_dispositivo = fechaDispositivo,
        contenido = json.parseToJsonElement(contenido).jsonObject,
    )

    // ------------------------------------------------------------------ pull
    /** Descarga grupos completos; cada página (grupos + cursor) se aplica en una transacción. */
    suspend fun traerCambios(limiteGrupos: Int = 50): Int {
        var aplicados = 0
        while (true) {
            val cursor = dao.estado()?.cursor ?: 0
            val pagina = api.pull(cursor, limiteGrupos)
            db.withTransaction {
                pagina.grupos.sortedBy { it.cursor_final }.forEach { g -> g.cambios.sortedBy { it.cursor }.forEach { aplicarCambio(it) } }
                val nuevoCursor = maxOf(cursor, pagina.siguiente_cursor, pagina.grupos.maxOfOrNull { it.cursor_final } ?: cursor)
                val e = dao.estado() ?: EstadoLocalEntidad()
                dao.guardarEstado(e.copy(cursor = nuevoCursor))
                integrarAcks(nuevoCursor)
            }
            aplicados += pagina.grupos.size
            if (!pagina.hay_mas || pagina.grupos.isEmpty()) break
        }
        podarVentas()
        return aplicados
    }

    /** ACK recibido y su grupo ya en B: se retira el efecto de P una sola vez. */
    private suspend fun integrarAcks(cursor: Long) {
        dao.ackIntegrables(cursor).forEach {
            dao.retirarEfectos(it.id)
            dao.actualizarOperacion(it.copy(estado = EstadoOperacion.SINCRONIZADA))
        }
    }

    private suspend fun aplicarCambio(c: CambioRespuesta) {
        when (c.entidad) {
            "producto" -> {
                aplicarProducto(json.decodeFromJsonElement(ProductoRespuesta.serializer(), c.contenido))
                // El snapshot de un producto creado offline ya trae su stock inicial.
                retirarPorMarcador("producto", c.entidad_id)
            }
            "categoria" -> aplicarCategoria(json.decodeFromJsonElement(CategoriaRespuesta.serializer(), c.contenido))
            "codigo" -> if (c.tipo_cambio == "ELIMINAR_TECNICO") {
                dao.desactivarCodigo(c.entidad_id)
            } else {
                val cod = json.decodeFromJsonElement(CodigoRespuesta.serializer(), c.contenido)
                dao.guardarCodigos(listOf(CodigoEntidad(cod.id, cod.producto_id, cod.codigo, cod.tipo, cod.formato, cod.activo, cod.version)))
            }
            "venta" -> if ("total_centimos" !in c.contenido) {
                // Los grupos de devolución/anulación publican solo {id, estado}: no hay snapshot completo.
                // ANULADA es terminal: un DEVUELTA_* posterior del grupo no la revierte.
                c.contenido["estado"]?.jsonPrimitive?.contentOrNull?.let {
                    if (dao.venta(c.entidad_id)?.estado != "ANULADA") dao.cambiarEstadoVenta(c.entidad_id, it)
                }
            } else {
                aplicarVenta(json.decodeFromJsonElement(VentaRespuesta.serializer(), c.contenido))
                retirarPorMarcador("venta", c.entidad_id)
            }
            "operacion_inventario" -> retirarPorMarcador("operacion_inventario", c.entidad_id)
            "conteo" -> {
                // No pisar un conteo con cuentas locales aún no confirmadas por el servidor.
                if (dao.contarNoConfirmadasQueMencionan(c.entidad_id) == 0) {
                    aplicarConteo(json.decodeFromJsonElement(ConteoRespuesta.serializer(), c.contenido))
                }
            }
            "configuracion" -> {
                val conf = json.decodeFromJsonElement(ConfiguracionRespuesta.serializer(), c.contenido)
                dao.estado()?.let { dao.guardarEstado(it.copy(nombreNegocio = conf.nombre_negocio)) }
            }
            else -> Unit // devolucion y otros: su efecto llega por los snapshots de venta/producto.
        }
    }

    /** Pull antes que el ACK: el grupo prueba que el efecto ya está en B. */
    private suspend fun retirarPorMarcador(entidad: String, id: String) {
        val op = dao.operacionPorMarcador(entidad, id) ?: return
        dao.retirarEfectos(op.id)
    }

    private suspend fun aplicarProducto(p: ProductoRespuesta) {
        dao.guardarProducto(
            ProductoEntidad(
                id = p.id, categoriaId = p.categoria_id, codigoInterno = p.codigo_interno, nombre = p.nombre,
                marca = p.marca, numeroParte = p.numero_parte, descripcion = p.descripcion,
                precioVentaCentimos = p.precio_venta_centimos, stockBase = p.stock_actual, stockMinimo = p.stock_minimo,
                activo = p.activo, version = p.version, versionStock = p.version_stock, origenLocal = false,
            ),
        )
        dao.borrarCodigosDe(p.id)
        dao.guardarCodigos(p.codigos.map { CodigoEntidad(it.id, it.producto_id, it.codigo, it.tipo, it.formato, it.activo, it.version) })
    }

    private suspend fun aplicarCategoria(c: CategoriaRespuesta) {
        dao.guardarCategoria(CategoriaEntidad(c.id, c.nombre, c.descripcion, c.activo, c.version, origenLocal = false))
    }

    private suspend fun aplicarVenta(v: VentaRespuesta) {
        val local = dao.venta(v.id)
        dao.guardarVenta(
            VentaEntidad(
                id = v.id, codigoVenta = v.codigo_venta, fecha = v.fecha, estado = v.estado,
                subtotalCentimos = v.subtotal_centimos, descuentoCentimos = v.descuento_centimos, totalCentimos = v.total_centimos,
                nombreNegocio = v.nombre_negocio, origenLocal = false, operacionId = local?.operacionId,
            ),
        )
        dao.borrarDetallesVenta(v.id)
        dao.borrarPagosVenta(v.id)
        dao.guardarDetallesVenta(
            v.detalles.map {
                DetalleVentaEntidad(it.id, v.id, it.producto_id, it.nombre_producto, it.codigo_producto, it.cantidad,
                    it.precio_unitario_centimos, it.subtotal_centimos, it.descuento_asignado_centimos, it.total_centimos)
            },
        )
        dao.guardarPagosVenta(v.pagos.map { PagoVentaEntidad(it.id, v.id, it.metodo, it.importe_centimos, it.recibido_centimos, it.vuelto_centimos) })
    }

    private suspend fun aplicarConteo(c: ConteoRespuesta) {
        dao.guardarConteo(ConteoEntidad(c.id, c.tipo, c.estado, c.iniciado_en, c.version, origenLocal = false))
        dao.borrarDetallesConteo(c.id)
        dao.guardarDetallesConteo(
            c.detalles.map { DetalleConteoEntidad(c.id, it.producto_id, it.stock_esperado, it.cantidad_contada, it.version_stock, it.observacion) },
        )
    }

    private suspend fun podarVentas() {
        val limite = reloj().minus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString()
        db.withTransaction {
            // Los hijos primero: sin claves foráneas en Room, borrar solo la venta dejaría
            // detalles y pagos huérfanos para siempre (AC-30, historial de 30 días).
            dao.podarDetallesVenta(limite)
            dao.podarPagosVenta(limite)
            dao.podarVentas(limite)
        }
    }

    // ------------------------------------------------------------------ época anterior (ADR-0003 C)
    /** Operaciones que quedaron en una época anterior y esperan la decisión del propietario. */
    suspend fun operacionesDeEpocaAnterior(): List<OperacionEntidad> = dao.deEpocaAnterior()

    /**
     * Antes de decidir se consulta el servidor: si ya existe un recibo, la operación SÍ
     * tuvo efecto (p. ej. se perdió la respuesta) y no se puede volver a sellar ni
     * declarar no ocurrida. Un error de red es resultado incierto: no se decide nada (I7).
     */
    private suspend fun adoptarReciboExistente(op: OperacionEntidad): Boolean {
        val recibo = try {
            api.recibo(op.id)
        } catch (e: ApiError) {
            if (e.estadoHttp == 404) return false
            throw e
        }
        val cursor = api.estadoControl().ultimo_cursor
        db.withTransaction {
            val actual = dao.operacion(op.id) ?: return@withTransaction
            dao.actualizarOperacion(
                when {
                    recibo.estado == "PROCESADA" -> actual.copy(
                        estado = EstadoOperacion.ACK_RECIBIDO, cursorRecibo = cursor, recibo = recibo.resultado?.toString(),
                        errorCodigo = null, errorMensaje = null,
                    )
                    recibo.estado == "CONFLICTO" -> actual.copy(estado = EstadoOperacion.CONFLICTO, errorCodigo = recibo.error_codigo)
                    else -> actual.copy(estado = EstadoOperacion.ERROR, errorCodigo = recibo.error_codigo ?: recibo.estado)
                },
            )
        }
        return true
    }

    private suspend fun operacionDeEpocaAnterior(id: String): OperacionEntidad {
        val control = dao.estado()?.control() ?: ControlLocal()
        if (!control.puedeEscribir) {
            throw SyncError("SIN_AUTORIDAD", "Este equipo debe tener la autoridad activa para decidir sobre operaciones de otra época.")
        }
        val op = dao.operacion(id) ?: throw SyncError("OPERACION_NO_EXISTE", "La operación no existe.")
        val vigente = op.estado == EstadoOperacion.PENDIENTE || op.estado == EstadoOperacion.ENVIANDO
        if (op.errorCodigo != ERROR_EPOCA_ANTERIOR || !vigente) {
            throw SyncError("OPERACION_NO_ELEGIBLE", "La operación no está pendiente de otra época.")
        }
        return op
    }

    /**
     * Vuelve a sellar la operación con la época y la generación vigentes y la siguiente
     * secuencia. Mismo ID y mismo contenido; solo cambia el sobre (el hash incluye la
     * época). Es válido únicamente si el servidor nunca emitió un recibo para ese ID.
     * Devuelve false si el servidor ya tenía recibo (se adopta y no se vuelve a sellar).
     */
    suspend fun resellarOperacion(id: String): Boolean = candado.withLock {
        val op = operacionDeEpocaAnterior(id)
        if (adoptarReciboExistente(op)) return@withLock false
        db.withTransaction {
            val estado = dao.estado()!!
            val control = estado.control().consumirSecuencia()
            val actual = dao.operacion(id)!!
            val cuerpo = json.parseToJsonElement(actual.contenido).jsonObject
            dao.actualizarOperacion(
                actual.copy(
                    epoca = control.epoca,
                    secuenciaLocal = control.ultimaSecuencia,
                    generacion = requireNotNull(control.generacion),
                    hash = JsonCanonico.hashOperacion(actual.tipo, cuerpo, control.epoca),
                    estado = EstadoOperacion.PENDIENTE,
                    errorCodigo = INFO_RESELLADA,
                    errorMensaje = "Vuelta a sellar: época ${actual.epoca}, secuencia ${actual.secuenciaLocal} → " +
                        "época ${control.epoca}, secuencia ${control.ultimaSecuencia}.",
                ),
            )
            dao.guardarEstado(estado.conControl(control))
        }
        true
    }

    /**
     * Declara la operación no ocurrida: sin efecto. Se retira su efecto pendiente de
     * stock y la entidad local que creó, pero el registro de la cola se conserva con
     * el motivo. Ventas y entradas exigen confirmar que no hubo efecto físico (ADR-0002).
     * Devuelve false si el servidor ya tenía recibo.
     */
    suspend fun declararNoOcurrida(id: String, motivo: String, confirmarSinEfectoFisico: Boolean): Boolean = candado.withLock {
        val op = operacionDeEpocaAnterior(id)
        if (motivo.isBlank()) throw SyncError("MOTIVO_REQUERIDO", "Indica el motivo.")
        if ((op.tipo == "REGISTRAR_VENTA" || op.tipo == "ENTRADA") && !confirmarSinEfectoFisico) {
            throw SyncError("CONFIRMACION_REQUERIDA", "Confirma que la operación no ocurrió físicamente (no hubo venta ni ingreso).")
        }
        if (adoptarReciboExistente(op)) return@withLock false
        db.withTransaction {
            val actual = dao.operacion(id)!!
            dao.retirarEfectos(id)
            val marcador = actual.marcadorId
            if (marcador != null) when (actual.marcadorEntidad) {
                "venta" -> dao.cambiarEstadoVentaLocal(marcador, EstadoOperacion.NO_OCURRIDA)
                "producto" -> dao.desactivarProductoLocal(marcador)
                "categoria" -> dao.desactivarCategoriaLocal(marcador)
                "conteo" -> dao.cancelarConteoLocal(marcador)
            }
            dao.actualizarOperacion(
                actual.copy(estado = EstadoOperacion.NO_OCURRIDA, errorCodigo = EstadoOperacion.NO_OCURRIDA, errorMensaje = motivo.trim()),
            )
        }
        true
    }

    // ------------------------------------------------------------------ conflictos
    /** Conflictos resueltos en el servidor: pasan a ACK y se integran cuando el pull alcanza el cursor. */
    private suspend fun revisarConflictosResueltos(central: ControlCentral) {
        for (op in dao.enConflicto()) {
            val recibo = try {
                api.recibo(op.id)
            } catch (e: ApiError) {
                if (e.esTransitorio) throw e else continue
            }
            if (recibo.resuelto_en != null || recibo.estado == "PROCESADA") {
                db.withTransaction {
                    dao.actualizarOperacion(
                        op.copy(estado = EstadoOperacion.ACK_RECIBIDO, cursorRecibo = central.ultimoCursor, recibo = recibo.resultado?.toString()),
                    )
                }
            }
        }
    }

    /** Resolución manual ADR-0002 con un ID de resolución nuevo; el original no se borra. */
    suspend fun resolverConflicto(operacionId: String, accion: String, motivo: String, datos: JsonObject) = candado.withLock {
        if (motivo.isBlank()) throw SyncError("MOTIVO_REQUERIDO", "Indica el motivo de la resolución.")
        api.resolver(operacionId, ResolucionEntrada(UUID.randomUUID().toString(), motivo.trim(), accion, datos))
        val central = api.estadoControl().central()
        revisarConflictosResueltos(central)
        traerCambios()
    }
}
