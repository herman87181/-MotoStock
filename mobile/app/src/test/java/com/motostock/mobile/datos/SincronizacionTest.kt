package com.motostock.mobile.datos

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.motostock.mobile.dominio.EstadoLocal
import com.motostock.mobile.dominio.JsonCanonico
import com.motostock.mobile.dominio.ReglasVenta
import com.motostock.mobile.red.ApiError
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Room real (SQLite en memoria vía Robolectric) + servidor falso: cola, proyección
 * B + P, idempotencia, conflictos, fencing y transferencias.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SincronizacionTest {
    private lateinit var db: BaseDatos
    private lateinit var servidor: ServidorFalso
    private lateinit var repo: RepositorioLocal
    private lateinit var sync: Sincronizador
    private val dao get() = db.dao()
    private val p1 = "00000000-0000-0000-0000-000000000001"
    private val p2 = "00000000-0000-0000-0000-000000000002"

    @Before
    fun preparar() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), BaseDatos::class.java).build()
        servidor = ServidorFalso()
        servidor.producto(p1, stock = 5)
        servidor.producto(p2, stock = 10, precio = 2000, nombre = "Pastillas")
        repo = RepositorioLocal(db)
        sync = Sincronizador(db, servidor)
        sync.iniciarSesion("dueno", "x", "Moto")
    }

    @After
    fun cerrar() = db.close()

    private suspend fun conAutoridad() {
        sync.sincronizar() // bootstrap
        sync.activarInicial()
        assertEquals(EstadoLocal.ACTIVO.name, dao.estado()!!.estadoControl)
    }

    private suspend fun stock(id: String) = dao.productoProyectado(id)!!.stockProyectado

    private suspend fun vender(id: String, cantidad: Long, precio: Long = 1500) =
        repo.registrarVenta(listOf(RepositorioLocal.ItemVenta(id, cantidad)), 0, listOf(ReglasVenta.Pago("YAPE", precio * cantidad)))

    @Test
    fun ventaOfflineEnUnaTransaccion() = runBlocking<Unit> {
        conAutoridad()
        val r = vender(p1, 2)
        assertEquals("V-A001-000001", r.codigoVenta)
        val op = dao.noSincronizadasEnOrden().single()
        assertEquals(1L, op.secuenciaLocal)
        assertEquals(dao.estado()!!.epoca, op.epoca)
        assertEquals(JsonCanonico.hashOperacion(op.tipo, Json.parseToJsonElement(op.contenido).jsonObject, op.epoca), op.hash)
        assertEquals(3L, stock(p1))
        assertEquals(1L, dao.estado()!!.contadorVenta)
        assertNotNull(dao.venta(r.ventaId))
        // Stock insuficiente: no queda nada a medias (ni operación, ni contador, ni venta).
        val e = assertThrows(OperacionRechazada::class.java) { runBlocking { vender(p1, 4) } }
        assertEquals("STOCK_INSUFICIENTE", e.codigo)
        assertEquals(1, dao.noSincronizadasEnOrden().size)
        assertEquals(1L, dao.estado()!!.contadorVenta)
        assertEquals(1L, dao.estado()!!.ultimaSecuencia)
        // Secuencia monótona.
        vender(p2, 1, 2000)
        assertEquals(listOf(1L, 2L), dao.noSincronizadasEnOrden().map { it.secuenciaLocal })
    }

    @Test
    fun sinAutoridadNoSeRegistraNada() = runBlocking<Unit> {
        sync.sincronizar()
        val e = assertThrows(OperacionRechazada::class.java) { runBlocking { vender(p1, 1) } }
        assertEquals("SIN_AUTORIDAD", e.codigo)
        assertEquals(0, dao.noSincronizadasEnOrden().size)
        assertEquals(5L, stock(p1))
    }

    @Test
    fun pushYPullNoCuentanDosVeces() = runBlocking<Unit> {
        conAutoridad()
        vender(p1, 2)
        repo.registrarEntrada(listOf(RepositorioLocal.ItemVenta(p2, 4)), "Proveedor", null)
        assertEquals(14L, stock(p2))
        sync.sincronizar()
        assertEquals(3L, servidor.productos.getValue(p1).stock)
        assertEquals(3L, stock(p1))
        assertEquals(14L, stock(p2))
        assertEquals(0, dao.contarTodosEfectos())
        assertTrue(dao.todasLasOperaciones().all { it.estado == EstadoOperacion.SINCRONIZADA })
        sync.sincronizar()
        assertEquals(3L, stock(p1))
        assertEquals(2, servidor.procesadas)
    }

    @Test
    fun respuestaPerdidaReintentaMismoIdYPullAntesDelAckNoDuplica() = runBlocking<Unit> {
        conAutoridad()
        vender(p1, 2)
        val opId = dao.noSincronizadasEnOrden().single().id
        servidor.perderRespuestaPush = 1
        assertThrows(ApiError::class.java) { runBlocking { sync.sincronizar() } }
        assertEquals(EstadoOperacion.ENVIANDO, dao.operacion(opId)!!.estado) // incierta, no "fallida"
        // El pull llega antes del ACK: el grupo trae la venta y el stock ya descontado.
        sync.traerCambios()
        assertEquals(3L, dao.producto(p1)!!.stockBase)
        assertEquals(3L, stock(p1)) // no 1: el efecto local se retiró una sola vez
        sync.sincronizar()
        assertEquals(EstadoOperacion.SINCRONIZADA, dao.operacion(opId)!!.estado)
        assertEquals(1, servidor.procesadas)
        assertEquals(3L, stock(p1))
    }

    @Test
    fun conflictoDetieneLaColaYNoBorraNada() = runBlocking<Unit> {
        conAutoridad()
        servidor.productos.getValue(p1).stock = 1 // el servidor tiene menos de lo que el móvil cree
        vender(p1, 2)
        vender(p2, 1, 2000)
        sync.sincronizar()
        val ops = dao.noSincronizadasEnOrden()
        assertEquals(listOf(EstadoOperacion.CONFLICTO, EstadoOperacion.PENDIENTE), ops.map { it.estado })
        assertEquals("STOCK_INSUFICIENTE", ops[0].errorCodigo)
        assertEquals(10L, servidor.productos.getValue(p2).stock) // la segunda no se procesó
        assertEquals(2, dao.contarTodosEfectos())
        assertThrows(Sincronizador.SyncError::class.java) { runBlocking { sync.cerrarSesion() } }
    }

    @Test
    fun fencingDejaLaOperacionComoPendienteDeOtraEpoca() = runBlocking<Unit> {
        conAutoridad()
        vender(p1, 1)
        servidor.version += 5 // otra autoridad/época en el servidor
        servidor.estado = "MOBILE_ACTIVE"
        runCatching { sync.enviarPendientes() }
        val op = dao.noSincronizadasEnOrden().single()
        assertEquals(EstadoOperacion.PENDIENTE, op.estado)
        assertEquals("CONTROL_VERSION_OBSOLETA", op.errorCodigo)
        assertTrue(op.errorMensaje!!.startsWith("Pendiente de otra época"))
        assertEquals(4L, stock(p1))
    }

    @Test
    fun transferenciaMovilAPcCongelaDrenaYLiberaAntesDelRelease() = runBlocking<Unit> {
        conAutoridad()
        vender(p1, 1)
        vender(p2, 2, 2000)
        var estadoEnRelease: String? = null
        servidor.alRecibirRelease = { estadoEnRelease = dao.estado()!!.estadoControl }
        val c = sync.cederAutoridad(servidor.pcId)
        assertEquals(EstadoLocal.LIBERADO, c.estado)
        assertEquals(EstadoLocal.LIBERADO.name, estadoEnRelease)
        assertEquals("ORIGEN_LIBERADO", servidor.transferencia!!.etapa)
        assertEquals(2L, servidor.transferencia!!.secuencia_liberada)
        assertEquals(0, dao.contarNoSincronizadas())
        val e = assertThrows(OperacionRechazada::class.java) { runBlocking { vender(p1, 1) } }
        assertEquals("SIN_AUTORIDAD", e.codigo)
    }

    @Test
    fun cancelacionEnDrenajeEmiteEpocaNueva() = runBlocking<Unit> {
        conAutoridad()
        vender(p1, 1)
        val epocaAnterior = dao.estado()!!.epoca
        servidor.solicitar(com.motostock.mobile.red.ControlRequest("t-1", servidor.pcId, servidor.version, servidor.generacion))
        // Congelado durable (como tras reconciliar), sin haber liberado todavía.
        val e = dao.estado()!!
        dao.guardarEstado(e.conControl(e.control().congelar("t-1")))
        val c = sync.cancelarTransferencia("El destino no respondió")
        assertEquals(EstadoLocal.ACTIVO, c.estado)
        assertTrue(c.epoca > epocaAnterior)
        assertEquals(0L, c.ultimaSecuencia)
        // La venta de la época anterior se drenó (con recibo) antes de cancelar: nada queda huérfano.
        assertEquals(0, dao.contarSinReciboDeEpoca(epocaAnterior))
        assertEquals(0, dao.noSincronizadasEnOrden().size)
        assertEquals(4L, servidor.productos.getValue(p1).stock)
        assertEquals(1L, repo.let { vender(p1, 1); dao.noSincronizadasEnOrden().single().secuenciaLocal })
    }

    @Test
    fun activacionPcAMovilConRespuestaPerdidaSeConfirmaConsultando() = runBlocking<Unit> {
        sync.sincronizar()
        servidor.autoridadEnPc()
        servidor.perderRespuestaActivate = 1
        assertThrows(ApiError::class.java) { runBlocking { sync.solicitarAutoridad() } }
        assertEquals(EstadoLocal.ACTIVACION_PENDIENTE.name, dao.estado()!!.estadoControl)
        assertThrows(OperacionRechazada::class.java) { runBlocking { vender(p1, 1) } }
        sync.sincronizar() // consulta el estado central y reconcilia
        val e = dao.estado()!!
        assertEquals(EstadoLocal.ACTIVO.name, e.estadoControl)
        assertEquals(servidor.version, e.epoca)
        vender(p1, 1)
        sync.sincronizar()
        assertEquals(4L, servidor.productos.getValue(p1).stock)
    }

    @Test
    fun noSeAplicaBootstrapDestructivoConPendientes() = runBlocking<Unit> {
        conAutoridad()
        vender(p1, 1)
        dao.guardarEstado(dao.estado()!!.copy(bootstrapAplicado = false))
        val e = assertThrows(Sincronizador.SyncError::class.java) { runBlocking { sync.sincronizar() } }
        assertEquals("PENDIENTES_SIN_BASE", e.codigo)
        assertEquals(1, dao.noSincronizadasEnOrden().size)
        assertEquals(4L, stock(p1))
    }

    @Test
    fun altaDeProductoOfflineConPrefijoYCodigos() = runBlocking<Unit> {
        conAutoridad()
        val id = repo.crearProducto("cat-1", "Cadena", "DID", null, null, 4500, 3, 1,
            listOf(RepositorioLocal.CodigoNuevo("7750182001052", "EAN_13")))
        val p = dao.producto(id)!!
        assertEquals("MS-A001-000001", p.codigoInterno)
        assertEquals(3L, stock(id))
        assertNotNull(dao.buscarPorCodigo(listOf("7750182001052")))
        val e = assertThrows(OperacionRechazada::class.java) {
            runBlocking { repo.crearProducto("cat-1", "Otra", null, null, null, 100, 0, null, listOf(RepositorioLocal.CodigoNuevo("7750182001053", "EAN_13"))) }
        }
        assertEquals("CODIGO_INVALIDO", e.codigo)
        assertEquals(1L, dao.estado()!!.contadorProducto)
    }

    @Test
    fun conteoAjustaPorDiferenciaYDetectaStockCambiado() = runBlocking<Unit> {
        conAutoridad()
        val conteo = repo.iniciarConteo("PARCIAL", listOf(p1))
        repo.registrarCuenta(conteo, p1, 7, null)
        vender(p1, 1) // el stock cambia después de contar
        val e = assertThrows(OperacionRechazada::class.java) { runBlocking { repo.confirmarConteo(conteo, "ajuste", false) } }
        assertEquals("VERSION_STOCK_OBSOLETA", e.codigo)
        repo.registrarCuenta(conteo, p1, 7, null) // recontar
        repo.confirmarConteo(conteo, "ajuste", false)
        assertEquals(7L, stock(p1))
        sync.sincronizar()
        assertEquals(EstadoOperacion.SINCRONIZADA, dao.todasLasOperaciones().first().estado)
    }

    // ---------------------------------------------------------------- ADR-0003 C
    /** Simula un ciclo completo de transferencias: servidor y móvil pasan a una época nueva con autoridad. */
    private suspend fun saltoDeEpoca() {
        servidor.version += 2
        servidor.estado = "MOBILE_ACTIVE"
        servidor.autorizado = servidor.movilId
        val e = dao.estado()!!
        dao.guardarEstado(e.conControl(e.control().copy(epoca = servidor.version, ultimaSecuencia = 0)))
    }

    private suspend fun ventaEnEpocaAnterior(): OperacionEntidad {
        conAutoridad()
        vender(p1, 1)
        val original = dao.noSincronizadasEnOrden().single()
        saltoDeEpoca()
        runCatching { sync.enviarPendientes() }
        return dao.operacion(original.id)!!
    }

    @Test
    fun operacionDeEpocaAnteriorSeVuelveASellarConMismoIdYContenido() = runBlocking<Unit> {
        val original = ventaEnEpocaAnterior()
        assertEquals(ERROR_EPOCA_ANTERIOR, original.errorCodigo)
        assertEquals(listOf(original.id), sync.operacionesDeEpocaAnterior().map { it.id })
        assertTrue(sync.resellarOperacion(original.id))
        val nueva = dao.operacion(original.id)!!
        val control = dao.estado()!!.control()
        assertEquals(control.epoca, nueva.epoca)
        assertEquals(1L, nueva.secuenciaLocal)
        assertEquals(1L, control.ultimaSecuencia)
        assertEquals(original.contenido, nueva.contenido)
        assertEquals(JsonCanonico.hashOperacion(nueva.tipo, Json.parseToJsonElement(nueva.contenido).jsonObject, control.epoca), nueva.hash)
        assertEquals(EstadoOperacion.PENDIENTE, nueva.estado)
        assertTrue(nueva.errorMensaje!!.contains("secuencia ${original.secuenciaLocal}"))
        assertEquals(0, sync.operacionesDeEpocaAnterior().size)
        sync.sincronizar()
        assertEquals(EstadoOperacion.SINCRONIZADA, dao.operacion(original.id)!!.estado)
        assertEquals(1, servidor.procesadas)
        assertEquals(4L, stock(p1)) // una sola vez
        assertEquals(0, dao.contarTodosEfectos())
    }

    @Test
    fun siElServidorYaTieneReciboNoSeVuelveASellarNiSeDeclaraNoOcurrida() = runBlocking<Unit> {
        conAutoridad()
        vender(p1, 1)
        val opId = dao.noSincronizadasEnOrden().single().id
        servidor.perderRespuestaPush = 1 // el servidor procesó, la respuesta se perdió
        assertThrows(ApiError::class.java) { runBlocking { sync.sincronizar() } }
        saltoDeEpoca()
        runCatching { sync.enviarPendientes() }
        assertEquals(ERROR_EPOCA_ANTERIOR, dao.operacion(opId)!!.errorCodigo)
        assertEquals(false, sync.declararNoOcurrida(opId, "no fue", true))
        val adoptada = dao.operacion(opId)!!
        assertEquals(EstadoOperacion.ACK_RECIBIDO, adoptada.estado)
        assertEquals(1, adoptada.secuenciaLocal.toInt()) // no se tocó el sobre
        sync.sincronizar()
        assertEquals(EstadoOperacion.SINCRONIZADA, dao.operacion(opId)!!.estado)
        assertEquals(1, servidor.procesadas)
        assertEquals(4L, stock(p1))
    }

    @Test
    fun declararNoOcurridaRetiraElEfectoYConservaElRegistro() = runBlocking<Unit> {
        val original = ventaEnEpocaAnterior()
        assertEquals(4L, stock(p1))
        val sinConfirmar = assertThrows(Sincronizador.SyncError::class.java) { runBlocking { sync.declararNoOcurrida(original.id, "error de captura", false) } }
        assertEquals("CONFIRMACION_REQUERIDA", sinConfirmar.codigo)
        assertThrows(Sincronizador.SyncError::class.java) { runBlocking { sync.declararNoOcurrida(original.id, " ", true) } }
        assertTrue(sync.declararNoOcurrida(original.id, "error de captura", true))
        val op = dao.operacion(original.id)!!
        assertEquals(EstadoOperacion.NO_OCURRIDA, op.estado)
        assertEquals("error de captura", op.errorMensaje)
        assertEquals(original.contenido, op.contenido)
        assertEquals(5L, stock(p1))
        assertEquals(0, dao.contarTodosEfectos())
        assertEquals("NO_OCURRIDA", dao.venta(original.marcadorId!!)!!.estado)
        assertEquals(0, dao.contarNoSincronizadas())
        assertTrue(dao.todasLasOperaciones().any { it.id == original.id })
        sync.sincronizar()
        assertEquals(0, servidor.procesadas) // nunca se envía
        assertEquals(5L, stock(p1))
    }

    @Test
    fun decidirSobreEpocaAnteriorExigeAutoridadActiva() = runBlocking<Unit> {
        val original = ventaEnEpocaAnterior()
        val e = dao.estado()!!
        dao.guardarEstado(e.conControl(e.control().copy(estado = EstadoLocal.SIN_PERMISO)))
        val error = assertThrows(Sincronizador.SyncError::class.java) { runBlocking { sync.resellarOperacion(original.id) } }
        assertEquals("SIN_AUTORIDAD", error.codigo)
        assertEquals(EstadoOperacion.PENDIENTE, dao.operacion(original.id)!!.estado)
    }

    // ---------------------------------------------------------------- revisión P2/P3
    @Test
    fun stockInicialDeProductoOfflineEsEfectoPendienteYSeRetiraConElSnapshot() = runBlocking<Unit> {
        conAutoridad()
        val id = repo.crearProducto("cat-1", "Cadena", null, null, null, 4500, 3, null, emptyList())
        assertEquals(0L, dao.producto(id)!!.stockBase) // B no contiene stock inventado
        assertEquals(1, dao.contarTodosEfectos())
        assertEquals(3L, stock(id))
        sync.sincronizar()
        assertEquals(3L, dao.producto(id)!!.stockBase)
        assertEquals(0, dao.contarTodosEfectos())
        assertEquals(3L, stock(id)) // no 6
    }

    @Test
    fun altaDeProductoNoOcurridaNoDejaStockFantasma() = runBlocking<Unit> {
        conAutoridad()
        val id = repo.crearProducto("cat-1", "Cadena", null, null, null, 4500, 3, null, emptyList())
        val op = dao.noSincronizadasEnOrden().single()
        saltoDeEpoca()
        runCatching { sync.enviarPendientes() }
        assertTrue(sync.declararNoOcurrida(op.id, "duplicado", false))
        assertEquals(0L, stock(id))
        assertEquals(false, dao.producto(id)!!.activo)
    }

    @Test
    fun cerrarSesionSeBloqueaConOperacionesConReciboNoIntegradas() = runBlocking<Unit> {
        conAutoridad()
        vender(p1, 1)
        sync.enviarPendientes() // recibo sin pull: ACK_RECIBIDO
        assertEquals(EstadoOperacion.ACK_RECIBIDO, dao.todasLasOperaciones().single().estado)
        assertThrows(Sincronizador.SyncError::class.java) { runBlocking { sync.cerrarSesion() } }
        sync.sincronizar()
        assertEquals(0, dao.contarNoSincronizadas()) // integrada: ya no bloquea por pendientes
    }

    @Test
    fun loteCortadoPorConflictoDejaLasSiguientesPendientes() = runBlocking<Unit> {
        conAutoridad()
        servidor.recortarTrasConflicto = true
        servidor.productos.getValue(p1).stock = 1
        vender(p1, 2)
        vender(p2, 1, 2000)
        sync.enviarPendientes()
        assertEquals(listOf(EstadoOperacion.CONFLICTO, EstadoOperacion.PENDIENTE), dao.noSincronizadasEnOrden().map { it.estado })
    }

    @Test
    fun pullPaginadoNoDescuentaDosVecesElStock() = runBlocking<Unit> {
        conAutoridad()
        vender(p1, 1)
        vender(p2, 2, 2000)
        servidor.perderRespuestaPush = 1
        assertThrows(ApiError::class.java) { runBlocking { sync.sincronizar() } }
        sync.traerCambios(limiteGrupos = 1)
        assertEquals(0, dao.contarTodosEfectos())
        assertEquals(4L, stock(p1))
        assertEquals(8L, stock(p2))
    }

    // ---------------------------------------------------------------- catálogo offline
    @Test
    fun editarDesactivarYAsociarCodigosOfflineEncolanConLasVersionesEncadenadas() = runBlocking<Unit> {
        conAutoridad()
        sync.traerCambios()
        val v0 = dao.producto(p1)!!.version
        repo.editarProducto(p1, RepositorioLocal.CambiosProducto(nombre = "Bujía NGK", precioCentimos = 1800))
        repo.asociarCodigo(p1, "7501031311309", "EAN_13")
        val ops = dao.noSincronizadasEnOrden()
        assertEquals(listOf("EDITAR_PRODUCTO", "ASOCIAR_CODIGO"), ops.map { it.tipo })
        val edit = Json.parseToJsonElement(ops[0].contenido).jsonObject
        assertEquals(v0.toString(), edit.getValue("version_esperada").toString())
        assertEquals(setOf("id", "version_esperada", "nombre", "precio_venta_centimos"), edit.keys) // solo lo cambiado
        val asoc = Json.parseToJsonElement(ops[1].contenido).jsonObject
        assertEquals((v0 + 1).toString(), asoc.getValue("version_esperada").toString()) // la versión sube con cada operación
        assertEquals(1800L, dao.producto(p1)!!.precioVentaCentimos)
        assertEquals(v0 + 2, dao.producto(p1)!!.version)
        assertNotNull(dao.buscarPorCodigo(listOf("7501031311309")))
        // Duplicado y no quedarse sin códigos activos.
        val dup = assertThrows(OperacionRechazada::class.java) { runBlocking { repo.asociarCodigo(p2, "7501031311309", "EAN_13") } }
        assertEquals("CODIGO_DUPLICADO", dup.codigo)
        repo.cambiarActivoProducto(p1, false)
        assertEquals(false, dao.producto(p1)!!.activo)
        assertEquals("DESACTIVAR_PRODUCTO", dao.noSincronizadasEnOrden().last().tipo)
        val unico = dao.codigosDe(p1)
        val e = assertThrows(OperacionRechazada::class.java) { runBlocking { repo.desactivarCodigo(unico.first().id) } }
        assertEquals("UNICA_IDENTIFICACION", e.codigo) // solo hay uno activo (el asociado)
        sync.sincronizar()
        assertEquals(0, dao.contarNoSincronizadas())
        // Sin autoridad no se registra nada.
        val c = dao.estado()!!
        dao.guardarEstado(c.conControl(c.control().copy(estado = EstadoLocal.SIN_PERMISO)))
        assertEquals("SIN_AUTORIDAD", assertThrows(OperacionRechazada::class.java) { runBlocking { repo.editarProducto(p1, RepositorioLocal.CambiosProducto(nombre = "x")) } }.codigo)
    }

    /** AC-19: un refresh vencido no borra la cola ni la venta local; al reconectar se envía igual. */
    @Test
    fun refreshExpiradoConservaLaColaYLaVentaLocal() = runBlocking<Unit> {
        conAutoridad()
        val venta = vender(p1, 1)
        servidor.errorPush = ApiError(401, "SESION_INVALIDA", "Sesión vencida.")
        assertThrows(ApiError::class.java) { runBlocking { sync.sincronizar() } }

        assertEquals(1, dao.contarNoSincronizadas())
        val enCola = dao.noSincronizadasEnOrden().single()
        // El envío quedó marcado ENVIANDO; se reenvía con el mismo ID (idempotente).
        assertTrue(enCola.estado == "PENDIENTE" || enCola.estado == "ENVIANDO")
        assertEquals(4L, stock(p1))
        assertNotNull(dao.venta(venta.ventaId))

        // Recuperada la sesión, la misma operación (mismo ID) se confirma.
        sync.sincronizar()
        assertEquals(0, dao.contarNoSincronizadas())
        assertEquals(4L, stock(p1))
        assertEquals("SINCRONIZADA", dao.operacion(enCola.id)!!.estado)
        assertEquals("CONFIRMADA", dao.venta(venta.ventaId)!!.estado)
    }

    /** AC-30: se conservan 30 días de ventas sincronizadas; las pendientes locales nunca se podan. */
    @Test
    fun podaVentasSincronizadasConSusDetallesYPagosSinTocarLasLocales() = runBlocking<Unit> {
        conAutoridad()
        val ahora = Instant.now().truncatedTo(ChronoUnit.SECONDS)

        suspend fun sembrar(id: String, fecha: Instant, origenLocal: Boolean) {
            dao.guardarVenta(
                VentaEntidad(
                    id = id,
                    codigoVenta = "V-$id",
                    fecha = fecha.toString(),
                    estado = "CONFIRMADA",
                    subtotalCentimos = 100,
                    descuentoCentimos = 0,
                    totalCentimos = 100,
                    nombreNegocio = "Demo",
                    origenLocal = origenLocal,
                ),
            )
            dao.guardarDetallesVenta(listOf(DetalleVentaEntidad("d-$id", id, p1, "Foco", "C1", 1, 100, 100, 0, 100)))
            dao.guardarPagosVenta(listOf(PagoVentaEntidad("g-$id", id, "EFECTIVO", 100, 100, 0)))
        }

        sembrar("vieja", ahora.minus(31, ChronoUnit.DAYS), origenLocal = false)
        sembrar("reciente", ahora.minus(10, ChronoUnit.DAYS), origenLocal = false)
        sembrar("local", ahora.minus(40, ChronoUnit.DAYS), origenLocal = true)

        sync.traerCambios() // dispara la poda

        assertNull(dao.venta("vieja"))
        assertTrue(dao.detallesVenta("vieja").isEmpty())
        assertTrue(dao.pagosVenta("vieja").isEmpty())
        assertNotNull(dao.venta("reciente"))
        assertEquals(1, dao.detallesVenta("reciente").size)
        assertEquals(1, dao.pagosVenta("reciente").size)
        // Una venta local antigua aún sin confirmar se conserva.
        assertNotNull(dao.venta("local"))
    }
}
