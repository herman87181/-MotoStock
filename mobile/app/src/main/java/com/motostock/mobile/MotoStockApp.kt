package com.motostock.mobile

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import com.motostock.mobile.datos.BaseDatos
import com.motostock.mobile.datos.RepositorioLocal
import com.motostock.mobile.datos.ServicioDevoluciones
import com.motostock.mobile.datos.Sincronizador
import com.motostock.mobile.datos.TrabajoSync
import com.motostock.mobile.escaner.LectorRemoto
import com.motostock.mobile.escaner.Retroalimentacion
import com.motostock.mobile.notificaciones.NotificadorStock
import com.motostock.mobile.red.ApiCliente
import com.motostock.mobile.red.MotivoFin
import com.motostock.mobile.red.TiempoReal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import com.motostock.mobile.seguridad.AlmacenSeguro
import com.motostock.mobile.seguridad.AlmacenValoresSeguro
import com.motostock.mobile.seguridad.BloqueoApp
import com.motostock.mobile.seguridad.PinLocal

/** Dependencias de la app (sin framework de inyección: pocas piezas, creadas una vez). */
class Contenedor(private val context: Context) {
    private val prefs = context.getSharedPreferences("motostock_config", Context.MODE_PRIVATE)
    val tokens = AlmacenSeguro(context)
    val db: BaseDatos = BaseDatos.crear(context)
    val repositorio = RepositorioLocal(db)

    // PIN local opcional: solo bloquea la interfaz; no toca sesión, cola ni autoridad.
    val pin = PinLocal(AlmacenValoresSeguro(context))
    var inactividadPinMs: Long
        get() = prefs.getLong("inactividad_pin_ms", 60_000L)
        set(v) = prefs.edit { putLong("inactividad_pin_ms", v) }
    val bloqueo = BloqueoApp(pin, { SystemClock.elapsedRealtime() }, { inactividadPinMs })

    var urlApi: String = prefs.getString("url_api", null) ?: BuildConfig.API_URL_PREDETERMINADA
        private set

    var api: ApiCliente = ApiCliente(urlApi, tokens)
        private set

    var sincronizador: Sincronizador = Sincronizador(db, api)
        private set

    var devoluciones: ServicioDevoluciones = ServicioDevoluciones(db, api)
        private set

    val haySesion: Boolean get() = tokens.refresh() != null

    /** Solo sin sesión: cambiar de servidor con tokens vigentes mezclaría identidades. */
    fun cambiarUrl(nueva: String) {
        check(!haySesion) { "Cierra sesión antes de cambiar el servidor." }
        val normalizada = nueva.trim().trimEnd('/') + "/"
        prefs.edit { putString("url_api", normalizada) }
        urlApi = normalizada
        api = ApiCliente(normalizada, tokens)
        sincronizador = Sincronizador(db, api)
        devoluciones = ServicioDevoluciones(db, api)
    }

    fun programarSync() = TrabajoSync.programar(context)

    /** El permiso de notificaciones se pide una sola vez; negarlo no afecta nada más. */
    var pidioNotificaciones: Boolean
        get() = prefs.getBoolean("pidio_notificaciones", false)
        set(v) = prefs.edit { putBoolean("pidio_notificaciones", v) }

    // ---------------- tiempo real (WebSocket) y modo escáner remoto
    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Fin definitivo de la conexión en tiempo real; la UI reacciona (login, cambio de contraseña, aviso). */
    private val _finTiempoReal = MutableSharedFlow<MotivoFin>(extraBufferCapacity = 4)
    val finTiempoReal: SharedFlow<MotivoFin> = _finTiempoReal.asSharedFlow()

    val tiempoReal = TiempoReal(
        urlBase = { urlApi },
        token = { tokens.access() },
        renovarToken = { api.renovarAcceso(it) },
        alTerminar = ::alTerminarTiempoReal,
        alcance = alcance,
    )

    /** Lo fija la pantalla: "PIN", "CARRITO_ACTIVO", "SIN_PERMISO_CAMARA" o null si puede aceptar el lector. */
    @Volatile var motivoOcupadoLector: () -> String? = { null }

    val lector = LectorRemoto(
        canal = tiempoReal,
        alcance = alcance,
        motivoOcupado = {
            if (bloqueo.bloqueada.value) "PIN" else motivoOcupadoLector()
        },
        onLecturaConfirmada = { Retroalimentacion(context).confirmada() },
    )

    private val pedidosSync = Channel<Unit>(Channel.CONFLATED)

    private val notificadorStock = NotificadorStock(context)

    init {
        lector.iniciar()
        alcance.launch { db.dao().observarProductos("").collect { notificadorStock.alCambiarCatalogo(it) } }
        alcance.launch {
            // Los avisos del servidor solo piden sincronizar (REST/pull es la fuente de verdad).
            tiempoReal.eventos.collect { if (it.evento in EVENTOS_QUE_PIDEN_SYNC) pedidosSync.trySend(Unit) }
        }
        alcance.launch {
            for (p in pedidosSync) {
                if (haySesion) runCatching { sincronizador.sincronizar() }
                delay(1_000) // agrupa ráfagas de avisos
            }
        }
    }

    /** Solo en primer plano (la cámara y el modo lector también). */
    fun conectarTiempoReal() {
        if (haySesion) tiempoReal.iniciar()
    }

    fun desconectarTiempoReal() = tiempoReal.detener()

    private fun alTerminarTiempoReal(motivo: MotivoFin) {
        alcance.launch {
            when (motivo) {
                // La cola y los datos locales se conservan; solo se cierra la sesión local.
                MotivoFin.SESION_REVOCADA, MotivoFin.NO_AUTENTICADO -> tokens.borrar()
                MotivoFin.PASSWORD_TEMPORAL -> db.dao().estado()?.let { db.dao().guardarEstado(it.copy(debeCambiarPassword = true)) }
                MotivoFin.REEMPLAZADA -> Unit
            }
            _finTiempoReal.emit(motivo)
        }
    }

    private companion object {
        val EVENTOS_QUE_PIDEN_SYNC = setOf(
            "sync.required", "control.changed", "inventory.updated", "products.updated", "sales.created",
        )
    }
}

class MotoStockApp : Application() {
    lateinit var contenedor: Contenedor
        private set

    override fun onCreate() {
        super.onCreate()
        contenedor = Contenedor(this)
        if (contenedor.haySesion) {
            TrabajoSync.programarPeriodico(this)
            contenedor.programarSync()
        }
    }
}
