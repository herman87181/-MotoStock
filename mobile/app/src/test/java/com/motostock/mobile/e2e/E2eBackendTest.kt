package com.motostock.mobile.e2e

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.motostock.mobile.datos.BaseDatos
import com.motostock.mobile.datos.RepositorioLocal
import com.motostock.mobile.datos.control
import com.motostock.mobile.datos.ServicioDevoluciones
import com.motostock.mobile.datos.Sincronizador
import com.motostock.mobile.dominio.Devoluciones.Cantidades
import com.motostock.mobile.dominio.EstadoLocal
import com.motostock.mobile.dominio.ReglasVenta
import com.motostock.mobile.escaner.CodigoLeido
import com.motostock.mobile.escaner.EstadoLectura
import com.motostock.mobile.escaner.FaseLector
import com.motostock.mobile.escaner.LectorRemoto
import com.motostock.mobile.red.ApiCliente
import com.motostock.mobile.red.ApiError
import com.motostock.mobile.red.ControlActivate
import com.motostock.mobile.red.DispositivoEntrada
import com.motostock.mobile.red.LoginEntrada
import com.motostock.mobile.red.ReembolsoEntrada
import com.motostock.mobile.red.TiempoReal
import com.motostock.mobile.red.TokensEnMemoria
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * E2E contra el backend real sobre la base desechable de pruebas. Solo corre con
 * MOTOSTOCK_E2E_URL/USUARIO/PASSWORD (los define scripts/android_e2e.sh); sin ellos se omite.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class E2eBackendTest {
    private val url = System.getenv("MOTOSTOCK_E2E_URL")
    private val usuario = System.getenv("MOTOSTOCK_E2E_USUARIO")
    private val password = System.getenv("MOTOSTOCK_E2E_PASSWORD")
    private lateinit var db: BaseDatos
    private lateinit var api: ApiCliente
    private lateinit var tokensMovil: TokensEnMemoria
    private lateinit var sync: Sincronizador
    private lateinit var repo: RepositorioLocal
    private lateinit var devoluciones: ServicioDevoluciones

    @Before
    fun preparar() {
        assumeTrue("E2E omitido: define MOTOSTOCK_E2E_URL", url != null && usuario != null && password != null)
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), BaseDatos::class.java).build()
        tokensMovil = TokensEnMemoria()
        api = ApiCliente(url!!, tokensMovil)
        sync = Sincronizador(db, api)
        repo = RepositorioLocal(db)
        devoluciones = ServicioDevoluciones(db, api)
    }

    @After
    fun cerrar() { if (::db.isInitialized) db.close() }

    private suspend fun stock(id: String) = db.dao().productoProyectado(id)!!.stockProyectado

    @Test
    fun ventaDevolucionAnulacionYTransferenciaContraElBackendReal() = runBlocking<Unit> {
        sync.iniciarSesion(usuario!!, password!!, "Movil e2e")
        sync.sincronizar()
        assertEquals(EstadoLocal.ACTIVO, sync.activarInicial().estado)

        // Catálogo offline con stock inicial como efecto pendiente
        val cat = repo.crearCategoria("Frenos e2e", null)
        val prod = repo.crearProducto(cat, "Pastilla e2e", null, null, null, 1500, 10, 2, emptyList())
        assertEquals(10L, stock(prod))
        val r1 = sync.sincronizar()
        assertEquals(null, r1.detenidaPor)
        assertEquals(10L, stock(prod)) // sin doble conteo tras el ACK

        // Venta de 2 con YAPE
        val venta = repo.registrarVenta(listOf(RepositorioLocal.ItemVenta(prod, 2)), 0, listOf(ReglasVenta.Pago("YAPE", 3000)))
        sync.sincronizar()
        assertEquals(8L, stock(prod))
        assertEquals("CONFIRMADA", db.dao().venta(venta.ventaId)!!.estado)

        // Devolución parcial de 1 apta
        val linea = db.dao().detallesVenta(venta.ventaId).single()
        val dev = devoluciones.devolver(venta.ventaId, "Defecto", mapOf(linea.id to Cantidades(aptas = 1))) {
            listOf(ReembolsoEntrada("YAPE", it))
        }
        assertEquals(1500L, dev.importe_total_centimos)
        sync.sincronizar()
        assertEquals(9L, stock(prod))
        assertEquals("DEVUELTA_PARCIAL", db.dao().venta(venta.ventaId)!!.estado)

        // Otra venta y su anulación
        val v2 = repo.registrarVenta(listOf(RepositorioLocal.ItemVenta(prod, 3)), 0, listOf(ReembolsoPago(4500)))
        sync.sincronizar()
        assertEquals(6L, stock(prod))
        devoluciones.anular(v2.ventaId, "Venta duplicada")
        sync.sincronizar()
        assertEquals(9L, stock(prod))
        assertEquals("ANULADA", db.dao().venta(v2.ventaId)!!.estado)

        // Transferencia móvil -> PC
        val tokensPc = TokensEnMemoria()
        val apiPc = ApiCliente(url!!, tokensPc)
        val sesionPc = apiPc.login(LoginEntrada(usuario, password!!, DispositivoEntrada(tipo = "DESKTOP", nombre = "PC e2e")))
        val cedida = sync.cederAutoridad(sesionPc.dispositivo.id)
        assertTrue("estado tras ceder: ${cedida.estado}", cedida.estado == EstadoLocal.LIBERADO || cedida.estado == EstadoLocal.CONGELADO)
        val central = apiPc.estadoControl()
        val tr = requireNotNull(central.transferencia)
        val activa = apiPc.activar(ControlActivate(tr.transferencia_id, central.version_control, central.generacion_servidor, central.ultimo_cursor))
        assertEquals("DESKTOP_ACTIVE", activa.estado)
        sync.sincronizar()
        assertEquals(EstadoLocal.SIN_PERMISO, db.dao().estado()!!.control().estado)

        // PC -> móvil
        val devuelta = sync.solicitarAutoridad()
        assertEquals(EstadoLocal.ACTIVO, devuelta.estado)
        val v3 = repo.registrarVenta(listOf(RepositorioLocal.ItemVenta(prod, 1)), 0, listOf(ReglasVenta.Pago("EFECTIVO", 1500, 1500)))
        sync.sincronizar()
        assertEquals(8L, stock(prod))
        assertEquals("CONFIRMADA", db.dao().venta(v3.ventaId)!!.estado)

        // Vinculación QR PC ↔ móvil (AC-26): token de un solo uso generado en la PC.
        val invalido = runCatching { api.confirmarVinculacion("X".repeat(64)) }.exceptionOrNull()
        assertEquals("TOKEN_VINCULACION_INVALIDO", (invalido as ApiError).codigo)
        val token = apiPc.crearTokenVinculacion()
        val vinculo = api.confirmarVinculacion("  ${token.token}  ")
        assertEquals(sesionPc.dispositivo.id, vinculo.desktop_id)
        assertEquals(vinculo.id, api.vinculacionActual()?.id)
        val reusado = runCatching { api.confirmarVinculacion(token.token) }.exceptionOrNull()
        assertEquals("TOKEN_VINCULACION_INVALIDO", (reusado as ApiError).codigo)

        // WebSocket real del móvil (AC-27): LectorRemoto contra el backend, con la PC
        // representada por un socket crudo que inicia, recibe la lectura y confirma.
        val alcanceWs = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val httpWs = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build()
        val canal = TiempoReal(
            urlBase = { url!! },
            token = { tokensMovil.access() },
            renovarToken = { api.renovarAcceso(it) },
            alTerminar = {},
            alcance = alcanceWs,
        )
        val lector = LectorRemoto(canal, alcanceWs, motivoOcupado = { null })
        val pc = SocketCrudo()
        try {
            pc.abrir(httpWs, url!!.trimEnd('/') + "/ws", tokensPc.access()!!)
            pc.enviar("ping", buildJsonObject {})
            pc.esperar("pong")
            val movilId = api.me().dispositivo.id
            lector.iniciar()
            canal.iniciar()
            withTimeout(10_000) { canal.conectado.first { it } }
            // La PC ya está registrada; esperar el alta del móvil antes de iniciar.
            pc.esperar("device.connected") { it.datos["dispositivo_id"]?.jsonPrimitive?.content == movilId }

            pc.enviar(
                "scanner.start",
                buildJsonObject {
                    put("operacion_cliente_id", UUID.randomUUID().toString())
                    put("contexto", "CONSULTA")
                },
            )
            val sesionEscaneo = requireNotNull(pc.esperar("scanner.started").sesionId)
            assertEquals(sesionEscaneo, pc.esperar("scanner.ready").sesionId)
            withTimeout(10_000) {
                lector.estado.first { it.fase == FaseLector.ACTIVO && it.sesionId == sesionEscaneo }
            }

            val lectura = requireNotNull(lector.enviarLectura(CodigoLeido("E2E-WS-1", "CODE_128")))
            val barcode = pc.esperar("scanner.barcode")
            assertEquals(lectura, barcode.idEvento)
            assertEquals(sesionEscaneo, barcode.sesionId)
            pc.enviar(
                "scanner.ack",
                buildJsonObject {
                    put("id_evento_escaneo", lectura)
                    put("resultado", "ACEPTADO")
                },
                sesionEscaneo,
            )
            withTimeout(10_000) {
                lector.estado.first { e ->
                    e.lecturas.any { it.id == lectura && it.estado == EstadoLectura.CONFIRMADA }
                }
            }

            lector.detener("VENTA_CONFIRMADA")
            assertEquals(
                "VENTA_CONFIRMADA",
                pc.esperar("scanner.stopped").datos["motivo"]?.jsonPrimitive?.content,
            )
        } finally {
            lector.cerrar()
            canal.detener()
            pc.cerrar()
            httpWs.dispatcher.executorService.shutdown()
            alcanceWs.cancel()
        }
    }

    private fun ReembolsoPago(monto: Long) = ReglasVenta.Pago("EFECTIVO", monto, monto)
}
