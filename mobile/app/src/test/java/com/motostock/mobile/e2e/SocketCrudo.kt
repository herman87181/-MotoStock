package com.motostock.mobile.e2e

import com.motostock.mobile.red.EventoTiempoReal
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Socket crudo para el otro extremo del E2E (la PC cuando se prueba el cliente móvil).
 * Los eventos se encolan como sobres ya validados; las pruebas esperan por nombre.
 */
class SocketCrudo {
    private val cola = LinkedBlockingQueue<EventoTiempoReal>()
    private lateinit var socket: WebSocket

    fun abrir(cliente: OkHttpClient, url: String, token: String) {
        val peticion = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .build()
        socket = cliente.newWebSocket(
            peticion,
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    EventoTiempoReal.desde(text)?.let { cola.put(it) }
                }
            },
        )
    }

    fun enviar(
        evento: String,
        datos: JsonObject,
        sesionId: String? = null,
        idEvento: String = UUID.randomUUID().toString(),
    ) {
        val sobre = buildJsonObject {
            put("version", 1)
            put("evento", evento)
            put("id_evento", idEvento)
            sesionId?.let { put("sesion_id", it) }
            put("datos", datos)
        }
        socket.send(sobre.toString())
    }

    /** Espera el próximo evento con ese nombre (descarta los demás). */
    fun esperar(
        evento: String,
        ms: Long = 10_000,
        condicion: (EventoTiempoReal) -> Boolean = { true },
    ): EventoTiempoReal {
        val limite = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ms)
        while (true) {
            val restante = limite - System.nanoTime()
            if (restante <= 0) throw AssertionError("No llegó «$evento» en $ms ms")
            val recibido = cola.poll(restante, TimeUnit.NANOSECONDS) ?: continue
            if (recibido.evento == evento && condicion(recibido)) return recibido
        }
    }

    fun cerrar() {
        if (::socket.isInitialized) socket.close(1000, "fin e2e")
    }
}
