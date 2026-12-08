package com.motostock.mobile

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import com.motostock.mobile.datos.BaseDatos
import com.motostock.mobile.datos.RepositorioLocal
import com.motostock.mobile.datos.Sincronizador
import com.motostock.mobile.datos.TrabajoSync
import com.motostock.mobile.red.ApiCliente
import com.motostock.mobile.seguridad.AlmacenSeguro

/** Dependencias de la app (sin framework de inyección: pocas piezas, creadas una vez). */
class Contenedor(private val context: Context) {
    private val prefs = context.getSharedPreferences("motostock_config", Context.MODE_PRIVATE)
    val tokens = AlmacenSeguro(context)
    val db: BaseDatos = BaseDatos.crear(context)
    val repositorio = RepositorioLocal(db)

    var urlApi: String = prefs.getString("url_api", null) ?: BuildConfig.API_URL_PREDETERMINADA
        private set

    var api: ApiCliente = ApiCliente(urlApi, tokens)
        private set

    var sincronizador: Sincronizador = Sincronizador(db, api)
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
    }

    fun programarSync() = TrabajoSync.programar(context)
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
