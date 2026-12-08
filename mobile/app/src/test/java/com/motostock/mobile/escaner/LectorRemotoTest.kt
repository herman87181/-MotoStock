package com.motostock.mobile.escaner

import com.motostock.mobile.red.CanalTiempoReal
import com.motostock.mobile.red.EventoTiempoReal
import com.motostock.mobile.red.TiempoReal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Canal en memoria: registra lo enviado y permite simular caídas. */
class CanalFalso : CanalTiempoReal {
    data class Enviado(val evento: String, val datos: JsonObject, val sesionId: String?, val idEvento: String)

    private val _eventos = MutableSharedFlow<EventoTiempoReal>(extraBufferCapacity = 64)
    override val eventos: SharedFlow<EventoTiempoReal> = _eventos
    private val _conectado = MutableStateFlow(true)
    override val conectado: StateFlow<Boolean> = _conectado
    val enviados = mutableListOf<Enviado>()

    override fun enviar(evento: String, datos: JsonObject, sesionId: String?, idEvento: String): Boolean {
        if (!_conectado.value) return false
        enviados += Enviado(evento, datos, sesionId, idEvento)
        return true
    }

    fun conectar(valor: Boolean) { _conectado.value = valor }

    suspend fun recibir(evento: String, sesion: String? = null, datos: Map<String, String> = emptyMap()) {
        _eventos.emit(EventoTiempoReal(evento, "e-" + enviados.size + evento, sesion, JsonObject(datos.mapValues { JsonPrimitive(it.value) })))
    }

    fun barcodes() = enviados.filter { it.evento == "scanner.barcode" }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LectorRemotoTest {
    private val lectura = CodigoLeido("7501031311309", "EAN_13")
    private var ocupado: String? = null
    private val confirmadas = mutableListOf<Lectura>()
    private var n = 0

    private fun TestScope.lector(canal: CanalFalso) = LectorRemoto(
        canal, backgroundScope, { ocupado }, { confirmadas += it },
        reintentoMs = 1_000, maxIntentos = 3, nuevoId = { "lect-${++n}" },
    ).also { it.iniciar(); runCurrent() }

    private suspend fun TestScope.abrir(canal: CanalFalso, sesion: String = "s-1") {
        canal.recibir("scanner.start", sesion, mapOf("contexto" to "VENTA"))
        runCurrent()
    }

    @Test
    fun startResponderReadyYSoloElAckMuestraExito() = runTest {
        val canal = CanalFalso()
        val l = lector(canal)
        abrir(canal)
        assertEquals(FaseLector.ACTIVO, l.estado.value.fase)
        val ready = canal.enviados.single { it.evento == "scanner.ready" }
        assertEquals("s-1", ready.sesionId)
        assertEquals(JsonPrimitive(true), ready.datos["modo_lector"])

        val id = l.enviarLectura(lectura)!!
        runCurrent()
        val enviada = canal.barcodes().single()
        assertEquals(id, enviada.idEvento)
        assertEquals("7501031311309", enviada.datos["codigo"]!!.jsonPrimitive.content)
        // Sin ACK no hay éxito.
        assertEquals(EstadoLectura.ENVIADA, l.estado.value.lecturas.single().estado)
        assertTrue(confirmadas.isEmpty())
        canal.recibir("scanner.ack", "s-1", mapOf("id_evento_escaneo" to id, "resultado" to "ACEPTADO"))
        runCurrent()
        assertEquals(EstadoLectura.CONFIRMADA, l.estado.value.lecturas.single().estado)
        assertEquals(1, confirmadas.size)
        // Un ACK repetido no vuelve a anunciar el éxito.
        canal.recibir("scanner.ack", "s-1", mapOf("id_evento_escaneo" to id, "resultado" to "ACEPTADO"))
        runCurrent()
        assertEquals(1, confirmadas.size)
        // Nada de lo anterior toca inventario: el móvil solo emitió ready y barcode.
        assertEquals(setOf("scanner.ready", "scanner.barcode"), canal.enviados.map { it.evento }.toSet())
    }

    @Test
    fun ackQueNoEsAceptadoNoEsExito() = runTest {
        val canal = CanalFalso()
        val l = lector(canal)
        abrir(canal)
        val id = l.enviarLectura(lectura)!!
        runCurrent()
        canal.recibir("scanner.ack", "s-1", mapOf("id_evento_escaneo" to id, "resultado" to "STOCK_INSUFICIENTE"))
        runCurrent()
        val e = l.estado.value.lecturas.single()
        assertEquals(EstadoLectura.RECHAZADA, e.estado)
        assertEquals("Stock insuficiente.", e.mensaje)
        assertTrue(confirmadas.isEmpty())
    }

    @Test
    fun sinAckReintentaConElMismoIdYLuegoQuedaSinConfirmar() = runTest {
        val canal = CanalFalso()
        val l = lector(canal)
        abrir(canal)
        val id = l.enviarLectura(lectura)!!
        runCurrent()
        advanceTimeBy(1_100); runCurrent()
        advanceTimeBy(1_100); runCurrent()
        assertEquals(listOf(id, id, id), canal.barcodes().map { it.idEvento }) // mismo ID siempre
        advanceTimeBy(1_100); runCurrent()
        assertEquals(3, canal.barcodes().size)
        val e = l.estado.value.lecturas.single()
        assertEquals(EstadoLectura.SIN_CONFIRMAR, e.estado)
        assertTrue(confirmadas.isEmpty())
        // Reintento manual: mismo ID.
        l.reintentar(id)
        runCurrent()
        assertEquals(4, canal.barcodes().size)
        assertEquals(id, canal.barcodes().last().idEvento)
    }

    @Test
    fun cadaLecturaTieneSuPropioId() = runTest {
        val canal = CanalFalso()
        val l = lector(canal)
        abrir(canal)
        val a = l.enviarLectura(lectura)!!
        val b = l.enviarLectura(lectura)!!
        assertTrue(a != b)
    }

    @Test
    fun conexionPerdidaPausaYLaPcReanudaLaMismaSesion() = runTest {
        val canal = CanalFalso()
        val l = lector(canal)
        abrir(canal)
        canal.conectar(false); runCurrent()
        assertEquals(FaseLector.PAUSADO, l.estado.value.fase)
        assertNull(l.enviarLectura(lectura)) // pausado: no se acepta una lectura nueva
        canal.conectar(true); runCurrent()
        // La PC reanuda la misma sesión: el móvil confirma otra vez.
        abrir(canal)
        assertEquals(FaseLector.ACTIVO, l.estado.value.fase)
        assertEquals(2, canal.enviados.count { it.evento == "scanner.ready" })
    }

    @Test
    fun pendienteEnPausaSeReenviaTrasLaReanudacion() = runTest {
        val canal = CanalFalso()
        val l = lector(canal)
        abrir(canal)
        val id = l.enviarLectura(lectura)!!
        runCurrent()
        canal.conectar(false); runCurrent()
        advanceTimeBy(5_000); runCurrent() // sin conexión no se consumen intentos
        assertEquals(EstadoLectura.ENVIADA, l.estado.value.lecturas.single().estado)
        canal.conectar(true)
        abrir(canal) // la PC reanuda la misma sesión
        advanceTimeBy(100); runCurrent()
        assertEquals(id, canal.barcodes().last().idEvento)
        canal.recibir("scanner.ack", "s-1", mapOf("id_evento_escaneo" to id, "resultado" to "ACEPTADO"))
        runCurrent()
        assertEquals(EstadoLectura.CONFIRMADA, l.estado.value.lecturas.single().estado)
    }

    @Test
    fun unaSesionNuevaDescartaLosPendientesYNuncaLosReenvia() = runTest {
        val canal = CanalFalso()
        val l = lector(canal)
        abrir(canal, "s-1")
        l.enviarLectura(lectura)!!
        runCurrent()
        val antes = canal.barcodes().size
        abrir(canal, "s-2") // carrito nuevo
        advanceTimeBy(10_000); runCurrent()
        assertEquals(antes, canal.barcodes().size)
        val vieja = l.estado.value.lecturas.single()
        assertEquals(EstadoLectura.SIN_CONFIRMAR, vieja.estado)
        assertEquals("s-2", l.estado.value.sesionId)
        l.reintentar(vieja.id) // tampoco por reintento manual
        runCurrent()
        assertEquals(antes, canal.barcodes().size)
    }

    @Test
    fun ocupadoRespondeBusyYNoAbreElModo() = runTest {
        val canal = CanalFalso()
        val l = lector(canal)
        ocupado = "CARRITO_ACTIVO"
        abrir(canal)
        assertEquals(FaseLector.INACTIVO, l.estado.value.fase)
        val busy = canal.enviados.single()
        assertEquals("scanner.busy", busy.evento)
        assertEquals("CARRITO_ACTIVO", busy.datos["motivo"]!!.jsonPrimitive.content)
        assertTrue(canal.enviados.none { it.evento == "scanner.ready" })
        ocupado = "PIN"
        abrir(canal)
        assertEquals("PIN", canal.enviados.last().datos["motivo"]!!.jsonPrimitive.content)
    }

    @Test
    fun stoppedYErroresDeSesionCierranYMarcanSinConfirmar() = runTest {
        val canal = CanalFalso()
        val l = lector(canal)
        abrir(canal)
        l.enviarLectura(lectura)!!
        runCurrent()
        canal.recibir("scanner.stopped", "s-1", mapOf("motivo" to "VENCIDA"))
        runCurrent()
        assertEquals(FaseLector.INACTIVO, l.estado.value.fase)
        assertEquals(EstadoLectura.SIN_CONFIRMAR, l.estado.value.lecturas.single().estado)

        abrir(canal, "s-2")
        val id = l.enviarLectura(lectura)!!
        runCurrent()
        canal.recibir("error", "s-2", mapOf("codigo" to "EVENTO_CONFLICTO", "id_evento_referencia" to id, "mensaje" to "ID usado"))
        runCurrent()
        assertEquals(EstadoLectura.RECHAZADA, l.estado.value.lecturas.first { it.id == id }.estado)
        canal.recibir("error", "s-2", mapOf("codigo" to "SESION_CERRADA"))
        runCurrent()
        assertEquals(FaseLector.INACTIVO, l.estado.value.fase)
    }

    @Test
    fun salirDelModoEnviaStopYNoDejaPendientesVivos() = runTest {
        val canal = CanalFalso()
        val l = lector(canal)
        abrir(canal)
        l.enviarLectura(lectura)!!
        runCurrent()
        l.detener("USUARIO")
        runCurrent()
        assertEquals("scanner.stop", canal.enviados.last().evento)
        assertEquals("s-1", canal.enviados.last().sesionId)
        val total = canal.barcodes().size
        advanceTimeBy(10_000); runCurrent()
        assertEquals(total, canal.barcodes().size)
        assertEquals(EstadoLectura.SIN_CONFIRMAR, l.estado.value.lecturas.single().estado)
    }

    // ------------------------------------------------ extremo a extremo con WebSocket real (MockWebServer)
    @Test
    fun flujoCompletoSobreWebSocket() = runBlocking<Unit> {
        val servidor = MockWebServer().apply { start() }
        val recibidos = CopyOnWriteArrayList<String>()
        servidor.enqueue(
            MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send("""{"version":1,"evento":"scanner.start","id_evento":"x","sesion_id":"s-9","datos":{"operacion_cliente_id":"c","contexto":"VENTA","estado":"SOLICITADA"}}""")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    recibidos += text
                    val o = Json.parseToJsonElement(text).jsonObject
                    if (o["evento"]!!.jsonPrimitive.content == "scanner.barcode") {
                        val id = o["id_evento"]!!.jsonPrimitive.content
                        webSocket.send("""{"version":1,"evento":"scanner.ack","id_evento":"y","sesion_id":"s-9","datos":{"id_evento_escaneo":"$id","resultado":"ACEPTADO"}}""")
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
            }).build(),
        )
        val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val canal = TiempoReal({ servidor.url("/api/v1/").toString() }, { "tok" }, { false }, {}, alcance)
        val confirmadas = CopyOnWriteArrayList<Lectura>()
        val l = LectorRemoto(canal, alcance, { null }, { confirmadas += it })
        l.iniciar()
        canal.iniciar()
        withTimeout(5_000) { while (l.estado.value.fase != FaseLector.ACTIVO) delay(10) }
        l.enviarLectura(lectura)
        withTimeout(5_000) { while (confirmadas.isEmpty()) delay(10) }
        assertEquals(EstadoLectura.CONFIRMADA, l.estado.value.lecturas.single().estado)
        assertTrue(recibidos.any { it.contains("scanner.ready") && it.contains("\"sesion_id\":\"s-9\"") })
        canal.detener()
        alcance.cancel()
        servidor.close()
    }
}
