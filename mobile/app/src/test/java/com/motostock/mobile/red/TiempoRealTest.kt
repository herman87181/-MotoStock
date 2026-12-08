package com.motostock.mobile.red

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** Servidor WebSocket de prueba (MockWebServer): registra lo recibido y puede cerrar con un código. */
class ServidorWs(val cerrarAlAbrirCon: Int? = null, val alAbrir: (WebSocket) -> Unit = {}) {
    val recibidos = CopyOnWriteArrayList<String>()
    @Volatile var socket: WebSocket? = null

    val oyente = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket = webSocket
            if (cerrarAlAbrirCon != null) webSocket.close(cerrarAlAbrirCon, "prueba") else alAbrir(webSocket)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            recibidos += text
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
        }
    }
}

class TiempoRealTest {
    private lateinit var servidor: MockWebServer
    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val terminos = CopyOnWriteArrayList<MotivoFin>()
    private var access: String? = "tok-1"

    @Before
    fun iniciar() {
        servidor = MockWebServer()
        servidor.start()
    }

    @After
    fun cerrar() {
        clientes.forEach { it.detener() }
        alcance.cancel()
        servidor.close()
    }

    private fun encolar(ws: ServidorWs) = servidor.enqueue(MockResponse.Builder().webSocketUpgrade(ws.oyente).build())

    private val clientes = mutableListOf<TiempoReal>()

    private fun cliente(
        renovar: suspend (String?) -> Boolean = { false },
        ping: Long = 60_000,
        espera: Long = 200,
    ) = TiempoReal(
        urlBase = { servidor.url("/api/v1/").toString() },
        token = { access },
        renovarToken = renovar,
        alTerminar = { terminos += it },
        alcance = alcance,
        intervaloPingMs = ping,
        esperaMaximaMs = espera,
        azar = Random(1),
    ).also { clientes += it }

    private suspend fun esperar(ms: Long = 5_000, condicion: () -> Boolean) {
        withTimeout(ms) { while (!condicion()) delay(10) }
    }

    @Test
    fun handshakeUsaBearerEnCabeceraYNuncaEnLaUrl() = runBlocking<Unit> {
        val ws = ServidorWs()
        encolar(ws)
        val c = cliente().also { it.iniciar() }
        esperar { c.conectado.value }
        val req = servidor.takeRequest()
        assertEquals("/api/v1/ws", req.url.encodedPath)
        assertEquals("Bearer tok-1", req.headers["Authorization"])
        assertNull(req.url.query)
        assertFalse(req.url.toString().contains("tok-1"))
        c.detener()
    }

    @Test
    fun emiteEventosIgnoraPongYMensajesInvalidosYEnviaSobreValido() = runBlocking<Unit> {
        val ws = ServidorWs(alAbrir = {
            it.send("""{"version":1,"evento":"pong","id_evento":"a","datos":{}}""")
            it.send("no es json")
            it.send("""{"version":2,"evento":"x","id_evento":"b","datos":{}}""")
            it.send("""{"version":1,"evento":"sync.required","id_evento":"c","datos":{"cursor":7}}""")
        })
        encolar(ws)
        val c = cliente().also { it.iniciar() }
        val ev = withTimeout(5_000) { c.eventos.first() }
        assertEquals("sync.required", ev.evento)
        assertEquals("7", ev.datos["cursor"]!!.jsonPrimitive.content)
        assertTrue(c.enviar("scanner.ready", JsonObject(mapOf("modo_lector" to JsonPrimitive(true))), sesionId = "s-1", idEvento = "e-1"))
        esperar { ws.recibidos.isNotEmpty() }
        val enviado = kotlinx.serialization.json.Json.parseToJsonElement(ws.recibidos.first()).jsonObject
        assertEquals("1", enviado["version"]!!.jsonPrimitive.content)
        assertEquals("scanner.ready", enviado["evento"]!!.jsonPrimitive.content)
        assertEquals("e-1", enviado["id_evento"]!!.jsonPrimitive.content)
        assertEquals("s-1", enviado["sesion_id"]!!.jsonPrimitive.content)
        c.detener()
        assertFalse(c.enviar("ping")) // sin conexión no se encola
    }

    @Test
    fun enviaPingDeAplicacionPeriodico() = runBlocking<Unit> {
        val ws = ServidorWs()
        encolar(ws)
        val c = cliente(ping = 50).also { it.iniciar() }
        esperar { ws.recibidos.count { it.contains("\"evento\":\"ping\"") } >= 2 }
        c.detener()
    }

    @Test
    fun cierre4401RenuevaElTokenYReconectaConElNuevo() = runBlocking<Unit> {
        encolar(ServidorWs(cerrarAlAbrirCon = 4401))
        val ok = ServidorWs()
        encolar(ok)
        val usados = CopyOnWriteArrayList<String?>()
        val c = cliente(renovar = { usado -> usados += usado; access = "tok-2"; true }).also { it.iniciar() }
        esperar { c.conectado.value && usados.isNotEmpty() && servidor.requestCount == 2 }
        servidor.takeRequest()
        assertEquals("Bearer tok-2", servidor.takeRequest().headers["Authorization"])
        assertEquals(listOf<String?>("tok-1"), usados.toList())
        assertTrue(terminos.isEmpty())
        c.detener()
    }

    @Test
    fun cierre4401SinRenovacionTerminaLaSesion() = runBlocking<Unit> {
        encolar(ServidorWs(cerrarAlAbrirCon = 4401))
        val c = cliente(renovar = { false }).also { it.iniciar() }
        esperar { terminos.isNotEmpty() }
        assertEquals(listOf(MotivoFin.NO_AUTENTICADO), terminos.toList())
        delay(400)
        assertEquals(1, servidor.requestCount) // no reconecta
    }

    @Test
    fun cierres4403_4001_y_4000_no_reconectan() = runBlocking<Unit> {
        for ((codigo, motivo) in listOf(
            4403 to MotivoFin.PASSWORD_TEMPORAL, 4001 to MotivoFin.SESION_REVOCADA, 4000 to MotivoFin.REEMPLAZADA,
        )) {
            terminos.clear()
            val antes = servidor.requestCount
            encolar(ServidorWs(cerrarAlAbrirCon = codigo))
            val c = cliente().also { it.iniciar() }
            esperar { terminos.isNotEmpty() }
            assertEquals(listOf(motivo), terminos.toList())
            delay(400)
            assertEquals("no debe reconectar tras $codigo", antes + 1, servidor.requestCount)
            assertFalse(c.conectado.value)
        }
    }

    @Test
    fun cierreInesperadoReconectaConBackoff() = runBlocking<Unit> {
        encolar(ServidorWs(cerrarAlAbrirCon = 4408)) // inactividad
        val ok = ServidorWs()
        encolar(ok)
        val c = cliente().also { it.iniciar() }
        esperar(8_000) { servidor.requestCount == 2 && c.conectado.value }
        assertTrue(terminos.isEmpty())
        c.detener()
    }

    @Test
    fun caidaDeRedReintentaSinTerminarLaSesion() = runBlocking<Unit> {
        servidor.enqueue(MockResponse.Builder().code(503).build()) // el upgrade falla
        val ok = ServidorWs()
        encolar(ok)
        val c = cliente().also { it.iniciar() }
        esperar(8_000) { c.conectado.value }
        assertTrue(terminos.isEmpty())
        c.detener()
    }

    @Test
    fun backoffExponencialConJitterYTope() {
        val c = cliente(espera = 30_000)
        val limites = listOf(1000L, 2000L, 4000L, 8000L, 16000L, 30000L, 30000L)
        limites.forEachIndexed { intento, base ->
            repeat(50) {
                val e = c.esperaMs(intento)
                assertTrue("intento $intento: $e", e in (base / 2)..base)
            }
        }
        assertNotNull(c)
    }

    @Test
    fun sinTokenNoConecta() = runBlocking<Unit> {
        access = null
        val c = cliente().also { it.iniciar() }
        delay(300)
        assertEquals(0, servidor.requestCount)
        assertFalse(c.conectado.value)
        assertEquals(AtomicInteger(0).get(), terminos.size)
    }
}
