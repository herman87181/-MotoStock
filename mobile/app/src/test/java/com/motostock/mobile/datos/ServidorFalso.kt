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
import com.motostock.mobile.red.UsuarioRespuesta
import com.motostock.mobile.red.VentaAlta
import com.motostock.mobile.red.VentaRespuesta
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
    var perderRespuestaActivate = 0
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
        return PushRespuesta(resultados, cursor)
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
                val venta = VentaRespuesta(v.id, v.codigo_venta!!, v.fecha!!, v.fecha, "CONFIRMADA", "Repuestos Demo", 0, v.descuento_centimos, 0, "oi-$opId")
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

    override suspend fun dispositivos() = listOf(DispositivoItem(pcId, "Caja", "DESKTOP", true, null, "EN_LINEA"))
    override suspend fun reporteDiario(fecha: String?): ReporteVentasDiarias = error("no usado")

    /** La PC tiene la autoridad (para probar PC→móvil). */
    fun autoridadEnPc() { estado = "DESKTOP_ACTIVE"; autorizado = pcId; version++ }
}
