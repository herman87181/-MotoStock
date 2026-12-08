package com.motostock.mobile.red

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Error de API con el sobre uniforme `{"error":{codigo,mensaje,detalles,request_id}}`.
 * `estadoHttp` 0 indica fallo de red: el resultado es INCIERTO, no "no realizado" (I7).
 */
class ApiError(
    val estadoHttp: Int,
    val codigo: String,
    mensaje: String,
    val detalles: JsonObject = JsonObject(emptyMap()),
    val reintentarEnSegundos: Long? = null,
) : IOException(mensaje) {
    val esRed: Boolean get() = estadoHttp == 0
    val esTransitorio: Boolean get() = esRed || estadoHttp == 429 || estadoHttp >= 500
}

/** Tokens de sesión: el almacenamiento real cifra con Android Keystore. */
interface AlmacenTokens {
    fun access(): String?
    fun refresh(): String?
    fun guardar(access: String, refresh: String)
    fun borrar()
}

/** Cabeceras de mutación comercial REST (docs/05, ADR-0004). */
data class CabecerasMutacion(val idempotencyKey: String, val versionControl: Long, val generacionServidor: String)

/**
 * Operaciones del backend que usa el móvil. Interfaz para poder probar el motor de
 * sincronización con un servidor simulado sin red.
 */
interface ApiMotoStock {
    suspend fun login(entrada: LoginEntrada): SesionRespuesta
    suspend fun logout()
    suspend fun me(): MeRespuesta
    suspend fun cambiarPassword(entrada: CambioPasswordEntrada)
    suspend fun bootstrap(): BootstrapRespuesta
    suspend fun pull(cursor: Long, limiteGrupos: Int): PullRespuesta
    suspend fun push(entrada: PushEntrada): PushRespuesta
    suspend fun estadoSync(): EstadoSyncRespuesta
    suspend fun recibo(operacionId: String): ReciboRespuesta
    suspend fun conflictos(): ConflictosLista
    suspend fun resolver(conflictoId: String, entrada: ResolucionEntrada): ResolucionRespuesta
    suspend fun estadoControl(): ControlRespuesta
    suspend fun activarInicial(entrada: ControlActivateInicial): ControlRespuesta
    suspend fun activar(entrada: ControlActivate): ControlRespuesta
    suspend fun liberar(entrada: ControlRelease): ControlRespuesta
    suspend fun cancelar(entrada: ControlCancel): ControlRespuesta
    suspend fun solicitar(entrada: ControlRequest): ControlRespuesta
    suspend fun dispositivos(): List<DispositivoItem>
    suspend fun crearTokenVinculacion(): TokenVinculacionRespuesta
    suspend fun confirmarVinculacion(token: String): VinculacionRespuesta
    suspend fun vinculacionActual(): VinculacionRespuesta?
    suspend fun reporteDiario(fecha: String?): ReporteVentasDiarias
    suspend fun listarDevoluciones(ventaId: String): DevolucionesLista
    suspend fun registrarDevolucion(ventaId: String, entrada: DevolucionAlta, cabeceras: CabecerasMutacion): DevolucionRespuesta
    suspend fun anularVenta(ventaId: String, entrada: AnulacionAlta, cabeceras: CabecerasMutacion): DevolucionRespuesta
}

class ApiCliente(
    urlBase: String,
    private val tokens: AlmacenTokens,
    cliente: OkHttpClient? = null,
) : ApiMotoStock {
    private val base: HttpUrl = urlBase.trimEnd('/').plus("/").toHttpUrl()
    private val http: OkHttpClient = cliente ?: OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val json = JsonContrato.json
    private val mutexRefresh = Mutex()
    private val tipoJson = "application/json".toMediaType()

    override suspend fun login(entrada: LoginEntrada): SesionRespuesta {
        val sesion = llamar("POST", "auth/login", entrada, LoginEntrada.serializer(), SesionRespuesta.serializer(), autenticar = false)
        tokens.guardar(sesion.access_token, sesion.refresh_token)
        return sesion
    }

    override suspend fun logout() {
        llamarSinCuerpo("POST", "auth/logout")
        tokens.borrar()
    }

    override suspend fun me(): MeRespuesta = obtener("auth/me", MeRespuesta.serializer())

    override suspend fun cambiarPassword(entrada: CambioPasswordEntrada) {
        llamarSinCuerpo("POST", "auth/change-password", json.encodeToString(CambioPasswordEntrada.serializer(), entrada))
    }

    override suspend fun bootstrap(): BootstrapRespuesta = obtener("sync/bootstrap", BootstrapRespuesta.serializer())

    override suspend fun pull(cursor: Long, limiteGrupos: Int): PullRespuesta =
        obtener("sync/pull", PullRespuesta.serializer(), mapOf("cursor" to cursor.toString(), "limite_grupos" to limiteGrupos.toString()))

    override suspend fun push(entrada: PushEntrada): PushRespuesta =
        llamar("POST", "sync/push", entrada, PushEntrada.serializer(), PushRespuesta.serializer())

    override suspend fun estadoSync(): EstadoSyncRespuesta = obtener("sync/status", EstadoSyncRespuesta.serializer())

    override suspend fun recibo(operacionId: String): ReciboRespuesta =
        obtener("sync/operations/$operacionId", ReciboRespuesta.serializer())

    override suspend fun conflictos(): ConflictosLista =
        obtener("sync/conflicts", ConflictosLista.serializer(), mapOf("estado" to "CONFLICTO"))

    override suspend fun resolver(conflictoId: String, entrada: ResolucionEntrada): ResolucionRespuesta =
        llamar("POST", "sync/conflicts/$conflictoId/resolve", entrada, ResolucionEntrada.serializer(), ResolucionRespuesta.serializer())

    override suspend fun estadoControl(): ControlRespuesta = obtener("control/status", ControlRespuesta.serializer())

    override suspend fun activarInicial(entrada: ControlActivateInicial): ControlRespuesta =
        llamar("POST", "control/activate-inicial", entrada, ControlActivateInicial.serializer(), ControlRespuesta.serializer())

    override suspend fun activar(entrada: ControlActivate): ControlRespuesta =
        llamar("POST", "control/activate", entrada, ControlActivate.serializer(), ControlRespuesta.serializer())

    override suspend fun liberar(entrada: ControlRelease): ControlRespuesta =
        llamar("POST", "control/release", entrada, ControlRelease.serializer(), ControlRespuesta.serializer())

    override suspend fun cancelar(entrada: ControlCancel): ControlRespuesta =
        llamar("POST", "control/cancel", entrada, ControlCancel.serializer(), ControlRespuesta.serializer())

    override suspend fun solicitar(entrada: ControlRequest): ControlRespuesta =
        llamar("POST", "control/request", entrada, ControlRequest.serializer(), ControlRespuesta.serializer())

    override suspend fun dispositivos(): List<DispositivoItem> =
        obtener("dispositivos", ListSerializer(DispositivoItem.serializer()))

    override suspend fun crearTokenVinculacion(): TokenVinculacionRespuesta =
        llamar(
            "POST",
            "dispositivos/vinculaciones/token",
            JsonObject(emptyMap()),
            JsonObject.serializer(),
            TokenVinculacionRespuesta.serializer(),
        )

    override suspend fun confirmarVinculacion(token: String): VinculacionRespuesta =
        llamar(
            "POST",
            "dispositivos/vinculaciones/confirmar",
            VinculacionConfirmarEntrada(token.trim()),
            VinculacionConfirmarEntrada.serializer(),
            VinculacionRespuesta.serializer(),
        )

    override suspend fun vinculacionActual(): VinculacionRespuesta? =
        obtener("dispositivos/vinculaciones", VinculacionOpcional.serializer()).vinculacion

    override suspend fun reporteDiario(fecha: String?): ReporteVentasDiarias =
        obtener("reportes/ventas-diarias", ReporteVentasDiarias.serializer(), fecha?.let { mapOf("fecha" to it) } ?: emptyMap())

    override suspend fun listarDevoluciones(ventaId: String): DevolucionesLista =
        obtener("ventas/$ventaId/devoluciones", DevolucionesLista.serializer())

    override suspend fun registrarDevolucion(ventaId: String, entrada: DevolucionAlta, cabeceras: CabecerasMutacion): DevolucionRespuesta =
        mutacionComercial("ventas/$ventaId/devoluciones", entrada, DevolucionAlta.serializer(), DevolucionRespuesta.serializer(), cabeceras)

    override suspend fun anularVenta(ventaId: String, entrada: AnulacionAlta, cabeceras: CabecerasMutacion): DevolucionRespuesta =
        mutacionComercial("ventas/$ventaId/anular", entrada, AnulacionAlta.serializer(), DevolucionRespuesta.serializer(), cabeceras)

    /**
     * Mutación comercial REST con `Idempotency-Key`, `X-Control-Version` y
     * `X-Generacion-Servidor`. El móvil con autoridad registra sus mutaciones offline
     * por la cola (push ordenado por secuencia); esta vía es para operaciones solo
     * online (devoluciones y anulaciones) y debe reutilizar siempre la misma clave
     * al reintentar el mismo contenido.
     */
    suspend fun <E, R> mutacionComercial(
        ruta: String,
        cuerpo: E,
        entrada: KSerializer<E>,
        salida: KSerializer<R>,
        cabeceras: CabecerasMutacion,
        metodo: String = "POST",
    ): R = llamar(metodo, ruta, cuerpo, entrada, salida, extra = mapOf(
        "Idempotency-Key" to cabeceras.idempotencyKey,
        "X-Control-Version" to cabeceras.versionControl.toString(),
        "X-Generacion-Servidor" to cabeceras.generacionServidor,
    ))

    /**
     * Renueva el access token (refresh rotativo serializado). `true` si hay un token nuevo;
     * `false` si la sesión terminó (refresh rechazado). Lo usa el WebSocket tras un 4401.
     */
    suspend fun renovarAcceso(accessUsado: String?): Boolean = withContext(Dispatchers.IO) { renovar(accessUsado) }

    // ---------------------------------------------------------------------------------
    private suspend fun <R> obtener(ruta: String, salida: KSerializer<R>, query: Map<String, String> = emptyMap()): R {
        val texto = ejecutar("GET", ruta, null, query, emptyMap(), autenticar = true)
        return json.decodeFromString(salida, texto)
    }

    private suspend fun <E, R> llamar(
        metodo: String,
        ruta: String,
        cuerpo: E,
        entrada: KSerializer<E>,
        salida: KSerializer<R>,
        autenticar: Boolean = true,
        extra: Map<String, String> = emptyMap(),
    ): R {
        val texto = ejecutar(metodo, ruta, json.encodeToString(entrada, cuerpo), emptyMap(), extra, autenticar)
        return json.decodeFromString(salida, texto)
    }

    private suspend fun llamarSinCuerpo(metodo: String, ruta: String, cuerpo: String = "{}") {
        ejecutar(metodo, ruta, cuerpo, emptyMap(), emptyMap(), autenticar = true)
    }

    private suspend fun ejecutar(
        metodo: String,
        ruta: String,
        cuerpo: String?,
        query: Map<String, String>,
        extra: Map<String, String>,
        autenticar: Boolean,
    ): String = withContext(Dispatchers.IO) {
        val accessUsado = if (autenticar) tokens.access() else null
        val primera = enviar(metodo, ruta, cuerpo, query, extra, accessUsado)
        if (primera.first == 401 && autenticar && renovar(accessUsado)) {
            val segunda = enviar(metodo, ruta, cuerpo, query, extra, tokens.access())
            return@withContext procesar(segunda)
        }
        procesar(primera)
    }

    private data class Crudo(val first: Int, val cuerpo: String, val retryAfter: String?)

    private fun enviar(
        metodo: String,
        ruta: String,
        cuerpo: String?,
        query: Map<String, String>,
        extra: Map<String, String>,
        access: String?,
    ): Crudo {
        val url = base.newBuilder().addPathSegments(ruta).apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val req = Request.Builder().url(url).apply {
            header("Accept", "application/json")
            access?.let { header("Authorization", "Bearer $it") }
            extra.forEach { (k, v) -> header(k, v) }
            if (metodo == "GET") get() else method(metodo, (cuerpo ?: "{}").toRequestBody(tipoJson))
        }.build()
        try {
            http.newCall(req).execute().use { r ->
                return Crudo(r.code, r.body.string(), r.header("Retry-After"))
            }
        } catch (e: IOException) {
            // Sin respuesta: incierto. Nunca se registra el cuerpo (puede contener PIN/contraseña).
            throw ApiError(0, "SIN_CONEXION", "No se pudo contactar al servidor.")
        }
    }

    private fun procesar(c: Crudo): String {
        if (c.first in 200..299) return c.cuerpo.ifEmpty { "{}" }
        val error = runCatching { json.decodeFromString(ErrorRespuesta.serializer(), c.cuerpo).error }.getOrNull()
        throw ApiError(
            estadoHttp = c.first,
            codigo = error?.codigo ?: "HTTP_${c.first}",
            mensaje = error?.mensaje ?: "Error del servidor (${c.first}).",
            detalles = error?.detalles ?: JsonObject(emptyMap()),
            reintentarEnSegundos = c.retryAfter?.toLongOrNull(),
        )
    }

    /** Refresh rotativo serializado: si otro hilo ya rotó el token, se reutiliza. */
    private suspend fun renovar(accessUsado: String?): Boolean = mutexRefresh.withLock {
        if (tokens.access() != null && tokens.access() != accessUsado) return@withLock true
        val refresh = tokens.refresh() ?: return@withLock false
        val crudo = enviar("POST", "auth/refresh", json.encodeToString(RefreshEntrada.serializer(), RefreshEntrada(refresh)), emptyMap(), emptyMap(), null)
        if (crudo.first !in 200..299) {
            if (crudo.first == 401) tokens.borrar()
            return@withLock false
        }
        val sesion = json.decodeFromString(SesionRespuesta.serializer(), crudo.cuerpo)
        tokens.guardar(sesion.access_token, sesion.refresh_token)
        true
    }
}
