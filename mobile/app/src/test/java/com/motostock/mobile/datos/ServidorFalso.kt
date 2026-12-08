package com.motostock.mobile.datos

import com.motostock.mobile.red.ApiError
import com.motostock.mobile.red.ApiMotoStock
import com.motostock.mobile.red.BootstrapRespuesta
import com.motostock.mobile.red.CambioPasswordEntrada
import com.motostock.mobile.red.CambioRespuesta
import com.motostock.mobile.red.CategoriaRespuesta
import com.motostock.mobile.red.ConfiguracionRespuesta
import com.motostock.mobile.red.ConflictosLista
import com.motostock.mobile.red.ControlActivate
import com.motostock.mobile.red.ControlActivateInicial
import com.motostock.mobile.red.ControlCancel
import com.motostock.mobile.red.ControlRelease
import com.motostock.mobile.red.ControlRequest
import com.motostock.mobile.red.ControlRespuesta
import com.motostock.mobile.red.DispositivoItem
import com.motostock.mobile.red.DispositivoRespuesta
import com.motostock.mobile.red.EntradaAlta
import com.motostock.mobile.red.ErrorOperacion
import com.motostock.mobile.red.EstadoSyncRespuesta
import com.motostock.mobile.red.GrupoCambios
import com.motostock.mobile.red.JsonContrato
import com.motostock.mobile.red.LoginEntrada
import com.motostock.mobile.red.MeRespuesta
import com.motostock.mobile.red.ProductoRespuesta
import com.motostock.mobile.red.PullRespuesta
import com.motostock.mobile.red.PushEntrada
import com.motostock.mobile.red.PushRespuesta
import com.motostock.mobile.red.ReciboRespuesta
import com.motostock.mobile.red.ReporteVentasDiarias
import com.motostock.mobile.red.ResolucionEntrada
import com.motostock.mobile.red.ResolucionRespuesta
import com.motostock.mobile.red.ResultadoOperacion
import com.motostock.mobile.red.SesionRespuesta
import com.motostock.mobile.red.TransferenciaInfo
import com.motostock.mobile.red.TokenVinculacionRespuesta
import com.motostock.mobile.red.UsuarioRespuesta
import com.motostock.mobile.red.VentaAlta
import com.motostock.mobile.red.VentaRespuesta
import com.motostock.mobile.red.VinculacionRespuesta
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Servidor en memoria con las reglas de autoridad del backend que importan al móvil:
 * fencing por época/generación, secuencia esperada, conflicto que bloquea, recibos
 * idempotentes, grupos de cambios con cursor y transferencias. No sustituye las
 * pruebas de PostgreSQL del backend; solo ejercita el cliente.
 */
class ServidorFalso(val movilId: String = "movil-1", val pcId: String = "pc-1") : ApiMotoStock {
    val generacion = "9b1f3c52-7d0e-4a8e-b1a3-5f0c2e6d8a41"
    private val json = JsonContrato.json

    data class Prod(var stock: Long, var versionStock: Long, val precio: Long, var version: Long = 1, val nombre: String)

    val productos = linkedMapOf<String, Prod>()
    var estado = "UNASSIGNED"
    var autorizado: String? = null
    var version = 0L
    var transferencia: TransferenciaInfo? = null
    var cursor = 0L
    val grupos = mutableListOf<GrupoCambios>()
    val recibos = linkedMapOf<String, ResultadoOperacion>()
    val secuencias = mutableMapOf<Long, Long>() // época → máxima secuencia aceptada
    var conflictoAbierto: String? = null
    var procesadas = 0
    /** Procesa el push pero simula que la respuesta se pierde (n veces). */
    var perderRespuestaPush = 0
    /** Falla el próximo push con este error (por ejemplo, refresh expirado: 401). */
    var errorPush: ApiError? = null
    var perderRespuestaActivate = 0
    val ventasSrv = linkedMapOf<String, VentaRespuesta>()
    val devolucionesSrv = mutableListOf<com.motostock.mobile.red.DevolucionRespuesta>()
    private val porClave = mutableMapOf<String, com.motostock.mobile.red.DevolucionRespuesta>()
    val clavesRecibidas = mutableListOf<String>()
    var perderRespuestaDevolucion = 0

    /** El push devuelve resultados solo hasta el primer CONFLICTO (el resto no se procesó ni se informa). */
    var recortarTrasConflicto = false
    /** Inspección del estado local justo cuando llega el release. */
    var alRecibirRelease: suspend () -> Unit = {}

    fun producto(id: String, stock: Long, precio: Long = 1500, nombre: String = "Bujía") {
        productos[id] = Prod(stock, 1, precio, nombre = nombre)
    }

    private fun snapshot(id: String): JsonObject {
        val p = productos.getValue(id)
        return json.encodeToJsonElement(
            ProductoRespuesta.serializer(),
            ProductoRespuesta(id, "cat-1", "MS-A001-0000" + id.takeLast(2), p.nombre, precio_venta_centimos = p.precio, stock_actual = p.stock,
                activo = true, version = p.version, version_stock = p.versionStock, creado_en = "2026-12-01T00:00:00Z", actualizado_en = "2026-12-01T00:00:00Z"),
        ).jsonObject
    }

    private fun grupo(cambios: List<Triple<String, String, JsonObject>>): Long {
        val lista = cambios.map { (entidad, id, contenido) -> CambioRespuesta(++cursor, entidad, id, "UPSERT", 1, contenido) }
        grupos += GrupoCambios("g$cursor", cursor, lista)
        return cursor
    }

    fun control() = ControlRespuesta(estado, autorizado, version, generacion, cursor, transferencia)

    // ---------------------------------------------------------------- API
    override suspend fun login(entrada: LoginEntrada) = SesionRespuesta(
        "a", "r", "bearer", "2026-12-08T00:00:00Z", UsuarioRespuesta("u", entrada.nombre_usuario, false),
        DispositivoRespuesta(movilId, "Moto", "MOBILE", true, "A001", 0, 0), control(),
    )

    override suspend fun logout() = Unit
    override suspend fun me(): MeRespuesta = error("no usado")
    override suspend fun cambiarPassword(entrada: CambioPasswordEntrada) = Unit

    override suspend fun bootstrap() = BootstrapRespuesta(
        cursor, control(), ConfiguracionRespuesta("Repuestos Demo", "PEN", "America/Lima", 1),
        listOf(CategoriaRespuesta("cat-1", "Encendido", null, true, 1)),
        productos.keys.map { json.decodeFromJsonElement(ProductoRespuesta.serializer(), snapshot(it)) },
    )

    override suspend fun pull(cursor: Long, limiteGrupos: Int): PullRespuesta {
        val pendientes = grupos.filter { it.cursor_final > cursor }
        val pagina = pendientes.take(limiteGrupos)
        return PullRespuesta(pagina, pagina.lastOrNull()?.cursor_final ?: cursor, pendientes.size > pagina.size, this.cursor)
    }

    override suspend fun push(entrada: PushEntrada): PushRespuesta {
        errorPush?.let { errorPush = null; throw it }
        val resultados = entrada.operaciones.map { op ->
            recibos[op.id]?.let { return@map it }
            fun noProcesada(codigo: String) = ResultadoOperacion(op.id, "NO_PROCESADA", cursor, error = ErrorOperacion(codigo, codigo))
            val drenando = estado == "TRANSFERRING" && transferencia?.etapa == "DRENANDO_MOVIL" && op.version_control == version - 1
            if (op.generacion_servidor != generacion) return@map noProcesada("GENERACION_OBSOLETA")
            if (!(estado == "MOBILE_ACTIVE" && autorizado == movilId && op.version_control == version) && !drenando) {
                return@map noProcesada("CONTROL_VERSION_OBSOLETA")
            }
            if (conflictoAbierto != null) return@map noProcesada("CONFLICTO_PENDIENTE")
            val esperada = (secuencias[op.version_control] ?: 0) + 1
            if (op.secuencia_local != esperada) return@map noProcesada("SECUENCIA_NO_ESPERADA")
            val r = aplicar(op.id, op.tipo, op.contenido)
            secuencias[op.version_control] = op.secuencia_local
            recibos[op.id] = r
            r
        }
        if (perderRespuestaPush > 0) {
            perderRespuestaPush--
            throw ApiError(0, "SIN_CONEXION", "respuesta perdida")
        }
        val devueltos = if (recortarTrasConflicto) {
            val i = resultados.indexOfFirst { it.estado == "CONFLICTO" }
            if (i >= 0) resultados.take(i + 1) else resultados
        } else resultados
        return PushRespuesta(devueltos, cursor)
    }

    private fun aplicar(opId: String, tipo: String, contenido: JsonObject): ResultadoOperacion = when (tipo) {
        "REGISTRAR_VENTA" -> {
            val v = json.decodeFromJsonElement(VentaAlta.serializer(), contenido)
            val falta = v.productos.firstOrNull { productos.getValue(it.producto_id).stock < it.cantidad }
            if (falta != null) {
                conflictoAbierto = opId
                ResultadoOperacion(opId, "CONFLICTO", cursor, error = ErrorOperacion("STOCK_INSUFICIENTE", "Stock insuficiente"))
            } else {
                v.productos.forEach { l -> productos.getValue(l.producto_id).apply { stock -= l.cantidad; versionStock++ } }
                procesadas++
                val detalles = v.productos.mapIndexed { i, l ->
                    val sub = l.cantidad * productos.getValue(l.producto_id).precio
                    com.motostock.mobile.red.DetalleVentaRespuesta("d-${v.id}-$i", l.producto_id, productos.getValue(l.producto_id).nombre, "COD", l.cantidad, productos.getValue(l.producto_id).precio, sub, 0, sub)
                }
                val sub = detalles.sumOf { it.subtotal_centimos }
                val venta = VentaRespuesta(v.id, v.codigo_venta!!, v.fecha!!, v.fecha, "CONFIRMADA", "Repuestos Demo", sub, v.descuento_centimos, sub - v.descuento_centimos, "oi-$opId",
                    detalles, v.pagos.mapIndexed { i, p -> com.motostock.mobile.red.PagoRespuesta("p-${v.id}-$i", p.metodo, p.importe_centimos, p.recibido_centimos, null) })
                ventasSrv[v.id] = venta
                val fin = grupo(v.productos.map { Triple("producto", it.producto_id, snapshot(it.producto_id)) } +
                    Triple("venta", v.id, json.encodeToJsonElement(VentaRespuesta.serializer(), venta).jsonObject))
                ResultadoOperacion(opId, "PROCESADA", fin, JsonObject(emptyMap()))
            }
        }
        "ENTRADA" -> {
            val e = json.decodeFromJsonElement(EntradaAlta.serializer(), contenido)
            e.productos.forEach { l -> productos.getValue(l.producto_id).apply { stock += l.cantidad; versionStock++ } }
            procesadas++
            val fin = grupo(e.productos.map { Triple("producto", it.producto_id, snapshot(it.producto_id)) } + Triple("operacion_inventario", e.id, JsonObject(emptyMap())))
            ResultadoOperacion(opId, "PROCESADA", fin, JsonObject(emptyMap()))
        }
        "CREAR_PRODUCTO" -> {
            val a = json.decodeFromJsonElement(com.motostock.mobile.red.ProductoAlta.serializer(), contenido)
            productos[a.id] = Prod(a.stock_inicial, 1, a.precio_venta_centimos, nombre = a.nombre)
            procesadas++
            ResultadoOperacion(opId, "PROCESADA", grupo(listOf(Triple("producto", a.id, snapshot(a.id)))), JsonObject(emptyMap()))
        }
        else -> {
            procesadas++
            ResultadoOperacion(opId, "PROCESADA", grupo(emptyList()), JsonObject(emptyMap()))
        }
    }

    override suspend fun estadoSync() = EstadoSyncRespuesta(control(), cursor, 0)

    override suspend fun recibo(operacionId: String): ReciboRespuesta {
        val r = recibos[operacionId] ?: throw ApiError(404, "OPERACION_NO_EXISTE", "no existe")
        return ReciboRespuesta(operacionId, "X", 1, version, "h", if (conflictoAbierto == operacionId) "CONFLICTO" else r.estado, recibido_en = "2026-12-07T00:00:00Z")
    }

    override suspend fun conflictos() = ConflictosLista(emptyList())
    override suspend fun resolver(conflictoId: String, entrada: ResolucionEntrada): ResolucionRespuesta = error("no usado")
    override suspend fun estadoControl() = control()

    override suspend fun activarInicial(entrada: ControlActivateInicial): ControlRespuesta {
        if (estado != "UNASSIGNED") {
            if (autorizado == movilId && version == entrada.version_control + 1) return control()
            throw ApiError(409, "CONTROL_YA_ASIGNADO", "asignado")
        }
        if (entrada.version_control != version) throw ApiError(409, "CONTROL_VERSION_OBSOLETA", "versión")
        if (entrada.cursor_aplicado < cursor) throw ApiError(409, "CURSOR_INSUFICIENTE", "cursor")
        estado = "MOBILE_ACTIVE"; autorizado = movilId; version++
        return control()
    }

    override suspend fun solicitar(entrada: ControlRequest): ControlRespuesta {
        if (transferencia?.transferencia_id == entrada.transferencia_id) return control()
        if (entrada.version_esperada != version) throw ApiError(409, "CONTROL_VERSION_OBSOLETA", "versión")
        val origen = autorizado!!
        val etapa = if (origen == movilId) "DRENANDO_MOVIL" else "PREPARANDO_DESTINO"
        transferencia = TransferenciaInfo(entrada.transferencia_id, origen, entrada.destino_id, etapa, cursor, null)
        estado = "TRANSFERRING"; version++
        return control()
    }

    override suspend fun liberar(entrada: ControlRelease): ControlRespuesta {
        alRecibirRelease()
        val t = transferencia!!
        if (t.etapa != "DRENANDO_MOVIL" || entrada.version_control != version) throw ApiError(409, "TRANSFERENCIA_NO_ACTIVA", "etapa")
        if (conflictoAbierto != null) throw ApiError(409, "CONFLICTOS_ABIERTOS", "conflictos")
        if ((secuencias[version - 1] ?: 0) != entrada.secuencia_final) throw ApiError(409, "SECUENCIA_INCOMPLETA", "secuencia")
        transferencia = t.copy(etapa = "ORIGEN_LIBERADO", secuencia_liberada = entrada.secuencia_final)
        return control()
    }

    override suspend fun activar(entrada: ControlActivate): ControlRespuesta {
        val t = transferencia!!
        if (t.etapa == "COMPLETADA" && autorizado == movilId) return control()
        if (entrada.version_control != version) throw ApiError(409, "CONTROL_VERSION_OBSOLETA", "versión")
        if (entrada.cursor_aplicado < (t.cursor_requerido ?: 0)) throw ApiError(409, "CURSOR_INSUFICIENTE", "cursor")
        estado = "MOBILE_ACTIVE"; autorizado = movilId; version++
        transferencia = t.copy(etapa = "COMPLETADA")
        if (perderRespuestaActivate > 0) {
            perderRespuestaActivate--
            throw ApiError(0, "SIN_CONEXION", "respuesta perdida")
        }
        return control()
    }

    override suspend fun cancelar(entrada: ControlCancel): ControlRespuesta {
        val t = transferencia!!
        if (t.etapa != "DRENANDO_MOVIL" && t.etapa != "PREPARANDO_DESTINO") throw ApiError(409, "CANCELACION_NO_SEGURA", "etapa")
        estado = "MOBILE_ACTIVE"; autorizado = movilId; version++
        transferencia = t.copy(etapa = "CANCELADA")
        return control()
    }

    override suspend fun listarDevoluciones(ventaId: String) =
        com.motostock.mobile.red.DevolucionesLista(devolucionesSrv.filter { it.venta_id == ventaId })

    override suspend fun registrarDevolucion(ventaId: String, entrada: com.motostock.mobile.red.DevolucionAlta, cabeceras: com.motostock.mobile.red.CabecerasMutacion) =
        devolucion(ventaId, entrada.id, "PARCIAL", entrada.motivo, entrada.detalles, entrada.reembolsos, cabeceras)

    override suspend fun anularVenta(ventaId: String, entrada: com.motostock.mobile.red.AnulacionAlta, cabeceras: com.motostock.mobile.red.CabecerasMutacion) =
        devolucion(ventaId, entrada.id_anulacion, "ANULACION", entrada.motivo, entrada.detalles, entrada.reembolsos, cabeceras)

    private fun devolucion(
        ventaId: String, id: String, tipo: String, motivo: String,
        detalles: List<com.motostock.mobile.red.DetalleDevolucionEntrada>,
        reembolsos: List<com.motostock.mobile.red.ReembolsoEntrada>,
        cab: com.motostock.mobile.red.CabecerasMutacion,
    ): com.motostock.mobile.red.DevolucionRespuesta {
        clavesRecibidas += cab.idempotencyKey
        porClave[cab.idempotencyKey]?.let { return it }
        if (cab.versionControl != version || cab.generacionServidor != generacion) throw ApiError(409, "CONTROL_VERSION_OBSOLETA", "versión")
        val venta = ventasSrv[ventaId] ?: throw ApiError(404, "VENTA_NO_EXISTE", "no existe")
        if (venta.estado == "ANULADA") throw ApiError(409, "VENTA_ANULADA", "anulada")
        val previas = devolucionesSrv.filter { it.venta_id == ventaId }.flatMap { it.detalles }
        val acumulado = mutableMapOf<String, Pair<Long, Long>>()
        previas.forEach { acumulado[it.detalle_venta_id] = (acumulado[it.detalle_venta_id] ?: (0L to 0L)).let { (c, i) -> (c + it.cantidad) to (i + it.importe_centimos) } }
        var total = 0L
        val salida = detalles.map { d ->
            val linea = venta.detalles.first { it.id == d.detalle_venta_id }
            val (c, i) = acumulado[d.detalle_venta_id] ?: (0L to 0L)
            if (c + d.cantidad > linea.cantidad) throw ApiError(409, "CANTIDAD_EXCEDIDA", "excedida")
            val importe = com.motostock.mobile.dominio.Dinero.importeDevolucion(linea.total_centimos, linea.cantidad, c, i, d.cantidad)
            acumulado[d.detalle_venta_id] = (c + d.cantidad) to (i + importe)
            total += importe
            if (d.reingresa_stock) productos.getValue(linea.producto_id).apply { stock += d.cantidad; versionStock++ }
            com.motostock.mobile.red.DetalleDevolucionRespuesta(d.detalle_venta_id, linea.producto_id, d.cantidad, d.reingresa_stock, importe)
        }
        if (reembolsos.sumOf { it.importe_centimos } != total) throw ApiError(409, "REEMBOLSO_NO_COINCIDE", "reembolso")
        val completo = venta.detalles.all { (acumulado[it.id]?.first ?: 0) == it.cantidad }
        val nuevoEstado = if (tipo == "ANULACION") "ANULADA" else if (completo) "DEVUELTA_TOTAL" else "DEVUELTA_PARCIAL"
        val actualizada = venta.copy(estado = nuevoEstado)
        ventasSrv[ventaId] = actualizada
        grupo(
            salida.filter { it.reingresa_stock }.map { it.producto_id }.distinct().map { Triple("producto", it, snapshot(it)) } +
                // El servidor real publica solo {id, estado} en los grupos de devolución.
                Triple("venta", ventaId, kotlinx.serialization.json.buildJsonObject { put("id", kotlinx.serialization.json.JsonPrimitive(ventaId)); put("estado", kotlinx.serialization.json.JsonPrimitive(nuevoEstado)) }),
        )
        val r = com.motostock.mobile.red.DevolucionRespuesta(
            id, ventaId, tipo, motivo, total, salida,
            reembolsos.map { com.motostock.mobile.red.ReembolsoRespuesta("r-$id-${it.metodo}", it.metodo, it.importe_centimos, "2026-12-08T00:00:00Z") },
            null, "2026-12-08T00:00:00Z", nuevoEstado,
        )
        devolucionesSrv += r
        porClave[cab.idempotencyKey] = r
        if (perderRespuestaDevolucion > 0) {
            perderRespuestaDevolucion--
            throw ApiError(0, "SIN_CONEXION", "respuesta perdida")
        }
        return r
    }

    override suspend fun dispositivos() = listOf(DispositivoItem(pcId, "Caja", "DESKTOP", true, null, "EN_LINEA"))
    private val tokensVinculacion = mutableSetOf<String>()
    private var vinculoActivo: VinculacionRespuesta? = null

    override suspend fun crearTokenVinculacion(): TokenVinculacionRespuesta {
        val token = "t".repeat(64)
        tokensVinculacion += token
        return TokenVinculacionRespuesta("token-1", token, "2026-12-08T12:05:00Z")
    }

    override suspend fun confirmarVinculacion(token: String): VinculacionRespuesta {
        if (!tokensVinculacion.remove(token)) {
            throw ApiError(409, "TOKEN_VINCULACION_INVALIDO", "Token inválido o vencido.")
        }
        val vinculo = VinculacionRespuesta("vinculo-1", movilId, pcId, "2026-12-08T12:00:00Z", null)
        vinculoActivo = vinculo
        return vinculo
    }

    override suspend fun vinculacionActual(): VinculacionRespuesta? = vinculoActivo
    override suspend fun reporteDiario(fecha: String?): ReporteVentasDiarias = error("no usado")

    /** La PC tiene la autoridad (para probar PC→móvil). */
    fun autoridadEnPc() { estado = "DESKTOP_ACTIVE"; autorizado = pcId; version++ }
}
