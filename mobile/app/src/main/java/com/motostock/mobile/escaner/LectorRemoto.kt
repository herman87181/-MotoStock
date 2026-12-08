package com.motostock.mobile.escaner

import com.motostock.mobile.dominio.Codigos
import com.motostock.mobile.red.CanalTiempoReal
import com.motostock.mobile.red.EventoTiempoReal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

enum class FaseLector {
    /** Sin sesión de escaneo. */
    INACTIVO,

    /** El móvil confirmó (`scanner.ready`) y puede enviar lecturas. */
    ACTIVO,

    /** La conexión se perdió con la sesión abierta; la PC debe reanudarla (misma sesión y carrito). */
    PAUSADO,
}

enum class EstadoLectura {
    /** Enviada; aún sin ACK de la PC. No se muestra como éxito. */
    ENVIADA,

    /** ACK ACEPTADO recibido: único estado de éxito. */
    CONFIRMADA,

    /** ACK con resultado distinto de ACEPTADO, o rechazo del servidor. */
    RECHAZADA,

    /** No llegó ACK tras los reintentos o se cerró la sesión: NO se agregó nada. */
    SIN_CONFIRMAR,
}

data class Lectura(
    val id: String,
    val sesionId: String,
    val codigo: String,
    val formato: String,
    val estado: EstadoLectura = EstadoLectura.ENVIADA,
    val resultado: String? = null,
    val mensaje: String? = null,
    val intentos: Int = 0,
)

data class EstadoLectorRemoto(
    val fase: FaseLector = FaseLector.INACTIVO,
    val sesionId: String? = null,
    val contexto: String? = null,
    val aviso: String? = null,
    val lecturas: List<Lectura> = emptyList(),
)

/**
 * Modo escáner remoto del móvil (docs/06, AC-27).
 *
 * - `scanner.start`: responde `scanner.ready` o `scanner.busy` según [motivoOcupado]
 *   (PIN activo, carrito, sin cámara); nunca fuerza al usuario.
 * - Cada lectura intencional lleva un UUID propio y se reenvía con ESE MISMO ID hasta
 *   recibir el ACK de la PC. Solo el ACK `ACEPTADO` marca éxito ([onLecturaConfirmada]).
 * - Una sesión nueva descarta las lecturas pendientes de la anterior: no se reenvían a
 *   otro carrito.
 * - Ningún evento de aquí vende ni ajusta stock: el móvil solo transporta códigos.
 */
class LectorRemoto(
    private val canal: CanalTiempoReal,
    private val alcance: CoroutineScope,
    private val motivoOcupado: () -> String?,
    private val onLecturaConfirmada: (Lectura) -> Unit = {},
    private val reintentoMs: Long = 4_000,
    private val maxIntentos: Int = 5,
    private val nuevoId: () -> String = { UUID.randomUUID().toString() },
) {
    private val _estado = MutableStateFlow(EstadoLectorRemoto())
    val estado: StateFlow<EstadoLectorRemoto> = _estado.asStateFlow()
    private val reintentos = mutableMapOf<String, Job>()
    private var trabajos: List<Job> = emptyList()

    /** Empieza a escuchar el canal; idempotente. */
    fun iniciar() {
        if (trabajos.isNotEmpty()) return
        trabajos = listOf(
            alcance.launch { canal.eventos.collect(::alEvento) },
            alcance.launch { canal.conectado.collect(::alCambiarConexion) },
        )
    }

    fun cerrar() {
        trabajos.forEach { it.cancel() }
        trabajos = emptyList()
        reintentos.values.forEach { it.cancel() }
        reintentos.clear()
    }

    // ---------------------------------------------------------------- acciones del usuario
    /** Una lectura intencional (ya validada por [normalizarLectura]). Devuelve su ID o null si no hay sesión activa. */
    fun enviarLectura(leido: CodigoLeido): String? {
        val e = _estado.value
        val sesion = e.sesionId ?: return null
        if (e.fase != FaseLector.ACTIVO) return null
        val codigo = Codigos.limpiarTransporte(leido.codigo)
        val lectura = Lectura(nuevoId(), sesion, codigo, leido.formato)
        _estado.update { it.copy(lecturas = (listOf(lectura) + it.lecturas).take(MAX_LECTURAS)) }
        transmitir(lectura.id)
        return lectura.id
    }

    /** Reintento manual de una lectura SIN_CONFIRMAR: mismo ID, misma sesión. */
    fun reintentar(id: String) {
        val l = _estado.value.lecturas.firstOrNull { it.id == id } ?: return
        if (l.estado != EstadoLectura.SIN_CONFIRMAR || l.sesionId != _estado.value.sesionId) return
        actualizar(id) { it.copy(estado = EstadoLectura.ENVIADA, intentos = 0) }
        transmitir(id)
    }

    /** El usuario sale del modo lector; los pendientes quedan SIN_CONFIRMAR. */
    fun detener(motivo: String = "USUARIO") {
        val sesion = _estado.value.sesionId ?: return
        canal.enviar("scanner.stop", JsonObject(mapOf("motivo" to JsonPrimitive(motivo))), sesion)
        cerrarSesion("Lector cerrado.")
    }

    // ---------------------------------------------------------------- eventos del servidor
    private fun alEvento(ev: EventoTiempoReal) {
        when (ev.evento) {
            "scanner.start" -> alStart(ev)
            "scanner.ack" -> alAck(ev)
            "scanner.stopped" -> if (ev.sesionId == _estado.value.sesionId) cerrarSesion("La PC cerró el lector.")
            "error" -> alError(ev)
            "session.revoked" -> cerrarSesion(null)
        }
    }

    private fun alStart(ev: EventoTiempoReal) {
        val sesion = ev.sesionId ?: return
        val motivo = motivoOcupado()
        if (motivo != null) {
            canal.enviar("scanner.busy", JsonObject(mapOf("motivo" to JsonPrimitive(motivo))), sesion)
            return
        }
        val actual = _estado.value
        if (actual.sesionId != null && actual.sesionId != sesion) descartarPendientes(actual.sesionId, "Se abrió una sesión nueva.")
        _estado.update {
            it.copy(
                fase = FaseLector.ACTIVO, sesionId = sesion, aviso = null,
                contexto = ev.datos["contexto"]?.jsonPrimitive?.contentOrNull,
            )
        }
        val ok = canal.enviar(
            "scanner.ready",
            JsonObject(mapOf("camara_permitida" to JsonPrimitive(true), "modo_lector" to JsonPrimitive(true))),
            sesion,
        )
        if (ok) reenviarPendientes(sesion)
    }

    private fun alAck(ev: EventoTiempoReal) {
        val id = ev.datos["id_evento_escaneo"]?.jsonPrimitive?.contentOrNull ?: return
        val resultado = ev.datos["resultado"]?.jsonPrimitive?.contentOrNull ?: return
        val mensaje = ev.datos["mensaje"]?.jsonPrimitive?.contentOrNull
        val previa = _estado.value.lecturas.firstOrNull { it.id == id } ?: return
        if (previa.estado == EstadoLectura.CONFIRMADA) return // ACK repetido: no se vuelve a anunciar
        reintentos.remove(id)?.cancel()
        val nueva = previa.copy(
            estado = if (resultado == "ACEPTADO") EstadoLectura.CONFIRMADA else EstadoLectura.RECHAZADA,
            resultado = resultado,
            mensaje = mensaje ?: textoResultado(resultado),
        )
        actualizar(id) { nueva }
        if (nueva.estado == EstadoLectura.CONFIRMADA) onLecturaConfirmada(nueva)
    }

    private fun alError(ev: EventoTiempoReal) {
        val codigo = ev.datos["codigo"]?.jsonPrimitive?.contentOrNull ?: return
        val referencia = ev.datos["id_evento_referencia"]?.jsonPrimitive?.contentOrNull
        when (codigo) {
            // La sesión ya no existe en el servidor: lo pendiente jamás se envía a otra.
            "SESION_CERRADA", "SESION_NO_EXISTE", "SESION_VENCIDA" -> cerrarSesion("La sesión de escaneo terminó.")
            // Este ID no puede aceptarse: no se reintenta.
            "EVENTO_CONFLICTO", "LECTURA_INVALIDA" -> referencia?.let { id ->
                reintentos.remove(id)?.cancel()
                actualizar(id) { it.copy(estado = EstadoLectura.RECHAZADA, mensaje = ev.datos["mensaje"]?.jsonPrimitive?.contentOrNull) }
            }
            "SESION_NO_ACTIVA", "DESTINO_NO_CONECTADO" ->
                _estado.update { it.copy(aviso = "La PC no está lista; la lectura queda pendiente de confirmación.") }
        }
    }

    private fun alCambiarConexion(conectado: Boolean) {
        if (conectado) return
        // Sesión abierta y conexión caída: PAUSADA hasta que la PC reanude la misma sesión.
        _estado.update { if (it.fase == FaseLector.ACTIVO) it.copy(fase = FaseLector.PAUSADO, aviso = "Sin conexión; esperando a la PC.") else it }
    }

    // ---------------------------------------------------------------- envío con reintentos
    private fun transmitir(id: String) {
        reintentos.remove(id)?.cancel()
        reintentos[id] = alcance.launch {
            while (true) {
                val l = _estado.value.lecturas.firstOrNull { it.id == id } ?: return@launch
                if (l.estado != EstadoLectura.ENVIADA) return@launch
                if (l.intentos >= maxIntentos) {
                    actualizar(id) { it.copy(estado = EstadoLectura.SIN_CONFIRMAR, mensaje = "La PC no confirmó la lectura; no se agregó.") }
                    return@launch
                }
                if (_estado.value.fase == FaseLector.ACTIVO && _estado.value.sesionId == l.sesionId) {
                    val ok = canal.enviar(
                        "scanner.barcode",
                        JsonObject(mapOf("codigo" to JsonPrimitive(l.codigo), "formato" to JsonPrimitive(l.formato))),
                        l.sesionId,
                        idEvento = l.id, // siempre el mismo ID de la lectura
                    )
                    if (ok) actualizar(id) { it.copy(intentos = it.intentos + 1) }
                }
                delay(reintentoMs)
            }
        }
    }

    private fun reenviarPendientes(sesion: String) {
        _estado.value.lecturas.filter { it.sesionId == sesion && it.estado == EstadoLectura.ENVIADA }.forEach { transmitir(it.id) }
    }

    private fun descartarPendientes(sesion: String, motivo: String) {
        _estado.value.lecturas.filter { it.sesionId == sesion && it.estado == EstadoLectura.ENVIADA }.forEach {
            reintentos.remove(it.id)?.cancel()
            actualizar(it.id) { l -> l.copy(estado = EstadoLectura.SIN_CONFIRMAR, mensaje = motivo) }
        }
    }

    private fun cerrarSesion(aviso: String?) {
        val sesion = _estado.value.sesionId
        if (sesion != null) descartarPendientes(sesion, "La sesión terminó antes del ACK; no se agregó.")
        _estado.update { it.copy(fase = FaseLector.INACTIVO, sesionId = null, contexto = null, aviso = aviso) }
    }

    private fun actualizar(id: String, cambio: (Lectura) -> Lectura) {
        _estado.update { e -> e.copy(lecturas = e.lecturas.map { if (it.id == id) cambio(it) else it }) }
    }

    private fun textoResultado(r: String) = when (r) {
        "DESCONOCIDO" -> "Código desconocido para la PC."
        "INACTIVO" -> "Producto inactivo."
        "STOCK_INSUFICIENTE" -> "Stock insuficiente."
        else -> "La PC no pudo procesar la lectura."
    }

    private companion object {
        const val MAX_LECTURAS = 30
    }
}
