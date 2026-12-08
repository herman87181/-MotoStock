package com.motostock.mobile.red

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.random.Random

/** Sobre de docs/06: `{version:1, evento, id_evento, sesion_id?, datos}`. */
data class EventoTiempoReal(val evento: String, val idEvento: String, val sesionId: String?, val datos: JsonObject) {
    companion object {
        /** null si no es un sobre válido de la versión 1 (se ignora, no se interpreta). */
        fun desde(texto: String): EventoTiempoReal? = runCatching {
            val o = JsonContrato.json.parseToJsonElement(texto).jsonObject
            if (o["version"]?.jsonPrimitive?.contentOrNull != "1") return null
            EventoTiempoReal(
                evento = o.getValue("evento").jsonPrimitive.content,
                idEvento = o.getValue("id_evento").jsonPrimitive.content,
                sesionId = (o["sesion_id"] as? JsonPrimitive)?.contentOrNull,
                datos = (o["datos"] as? JsonObject) ?: JsonObject(emptyMap()),
            )
        }.getOrNull()
    }
}

/** Códigos de cierre de ADR-0007. */
object CierreWs {
    const val REEMPLAZADA = 4000
    const val SESION_REVOCADA = 4001
    const val NO_AUTENTICADO = 4401
    const val PASSWORD_TEMPORAL = 4403
}

/** Por qué terminó la conexión de forma definitiva (no se reconecta sola). */
enum class MotivoFin { SESION_REVOCADA, NO_AUTENTICADO, PASSWORD_TEMPORAL, REEMPLAZADA }

/** Lo que necesita el modo escáner del transporte; permite probarlo sin sockets. */
interface CanalTiempoReal {
    val eventos: SharedFlow<EventoTiempoReal>
    val conectado: StateFlow<Boolean>

    /** false si no hay conexión: el mensaje NO se encola (el llamador decide reintentar). */
    fun enviar(evento: String, datos: JsonObject = JsonObject(emptyMap()), sesionId: String? = null, idEvento: String = UUID.randomUUID().toString()): Boolean
}

/**
 * WebSocket con OkHttp (ADR-0007). Bearer en la cabecera del handshake, nunca en la
 * URL ni en logs. El servidor acepta el upgrade y cierra con 4401/4403: este cliente
 * lo ve como cierre, no como error HTTP. No es fuente de verdad: ante cualquier
 * pérdida el estado se recupera por REST/pull.
 *
 * - `ping` de aplicación cada [intervaloPingMs] (25 s); el servidor cierra con 4408 tras 90 s mudo.
 * - Reconexión con backoff exponencial 1 s → [esperaMaximaMs] con jitter 50 %–100 %.
 * - 4401: renueva el token y reconecta; si no se puede renovar, la sesión terminó.
 * - 4403, 4001 y 4000: no reconectan solas; avisan por [alTerminar].
 */
class TiempoReal(
    private val urlBase: () -> String,
    private val token: () -> String?,
    /** Recibe el token usado en el handshake; true si hay uno nuevo, false si la sesión terminó. */
    private val renovarToken: suspend (String?) -> Boolean,
    private val alTerminar: (MotivoFin) -> Unit,
    private val alcance: CoroutineScope,
    cliente: OkHttpClient? = null,
    private val intervaloPingMs: Long = 25_000,
    private val esperaMaximaMs: Long = 30_000,
    private val azar: Random = Random.Default,
) : CanalTiempoReal {
    private val http: OkHttpClient = cliente ?: OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // el heartbeat de aplicación detecta conexiones muertas
        .build()

    private val _eventos = MutableSharedFlow<EventoTiempoReal>(extraBufferCapacity = 128)
    override val eventos: SharedFlow<EventoTiempoReal> = _eventos.asSharedFlow()
    private val _conectado = MutableStateFlow(false)
    override val conectado: StateFlow<Boolean> = _conectado.asStateFlow()

    private val candado = Any()
    private var activo = false
    private var socket: WebSocket? = null
    private var conexionId = 0
    private var intentos = 0
    private var tokenUsado: String? = null
    private var trabajoPing: Job? = null
    private var trabajoReintento: Job? = null

    fun iniciar() {
        synchronized(candado) {
            if (activo) return
            activo = true
            intentos = 0
        }
        abrir()
    }

    fun detener() {
        val s = synchronized(candado) {
            activo = false
            conexionId++
            trabajoPing?.cancel(); trabajoReintento?.cancel()
            _conectado.value = false
            socket.also { socket = null }
        }
        s?.close(1000, "cliente")
    }

    override fun enviar(evento: String, datos: JsonObject, sesionId: String?, idEvento: String): Boolean {
        val s = synchronized(candado) { if (_conectado.value) socket else null } ?: return false
        val sobre = buildJsonObject {
            put("version", 1)
            put("evento", evento)
            put("id_evento", idEvento)
            sesionId?.let { put("sesion_id", it) }
            put("datos", datos as JsonElement)
        }
        return s.send(sobre.toString())
    }

    private fun abrir() {
        val acceso = token()
        val miId: Int
        synchronized(candado) {
            if (!activo) return
            if (acceso == null) { // sin sesión local: no hay nada que conectar
                activo = false
                return
            }
            miId = ++conexionId
            tokenUsado = acceso
        }
        val url = urlBase().trimEnd('/').plus("/").toHttpUrl().newBuilder().addPathSegments("ws").build()
        val peticion = Request.Builder().url(url).header("Authorization", "Bearer $acceso").build()
        val nuevo = http.newWebSocket(peticion, Oyente(miId))
        synchronized(candado) { if (conexionId == miId) socket = nuevo else nuevo.cancel() }
    }

    private inner class Oyente(private val id: Int) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronized(candado) {
                if (id != conexionId || !activo) return
                intentos = 0
                _conectado.value = true
                trabajoPing?.cancel()
                trabajoPing = alcance.launch {
                    while (true) {
                        delay(intervaloPingMs)
                        enviar("ping")
                    }
                }
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (id != conexionId) return
            val evento = EventoTiempoReal.desde(text) ?: return
            if (evento.evento != "pong") _eventos.tryEmit(evento)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
            alCerrar(id, code)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = alCerrar(id, code)

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = alCerrar(id, null)
    }

    private fun alCerrar(id: Int, codigo: Int?) {
        val usado: String?
        synchronized(candado) {
            if (id != conexionId || !activo) return
            conexionId++ // invalida los demás callbacks de esta conexión
            socket = null
            trabajoPing?.cancel()
            _conectado.value = false
            usado = tokenUsado
            val fin = when (codigo) {
                CierreWs.SESION_REVOCADA -> MotivoFin.SESION_REVOCADA
                CierreWs.PASSWORD_TEMPORAL -> MotivoFin.PASSWORD_TEMPORAL
                CierreWs.REEMPLAZADA -> MotivoFin.REEMPLAZADA
                else -> null
            }
            if (fin != null) {
                activo = false
                alTerminar(fin)
                return
            }
        }
        if (codigo == CierreWs.NO_AUTENTICADO) {
            alcance.launch {
                val renovado = try { renovarToken(usado) } catch (e: Exception) { null }
                when (renovado) {
                    true -> reintentar()
                    false -> synchronized(candado) {
                        if (activo) { activo = false; alTerminar(MotivoFin.NO_AUTENTICADO) }
                    }
                    null -> reintentar() // sin red para renovar: se vuelve a intentar con backoff
                }
            }
            return
        }
        reintentar()
    }

    private fun reintentar() {
        val espera: Long
        synchronized(candado) {
            if (!activo) return
            espera = esperaMs(intentos++)
            trabajoReintento?.cancel()
            trabajoReintento = alcance.launch {
                delay(espera)
                abrir()
            }
        }
    }

    /** Backoff exponencial 1 s → máximo, con jitter entre 50 % y 100 % de la base. */
    fun esperaMs(intento: Int): Long {
        val base = min(esperaMaximaMs, 1000L shl min(intento, 10))
        return base / 2 + azar.nextLong(base / 2 + 1)
    }
}
