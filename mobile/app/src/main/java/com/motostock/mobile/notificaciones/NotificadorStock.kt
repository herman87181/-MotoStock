package com.motostock.mobile.notificaciones

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.motostock.mobile.MainActivity
import com.motostock.mobile.R
import com.motostock.mobile.datos.ProductoProyectado
import com.motostock.mobile.dominio.AlertasStock
import com.motostock.mobile.dominio.CruceStock
import com.motostock.mobile.dominio.NivelStock
import com.motostock.mobile.dominio.StockObservado

/**
 * Notificaciones locales de stock (AC-09), sin FCM. Si el usuario negó el permiso
 * POST_NOTIFICATIONS (Android 13+) simplemente no se muestran: el panel de alertas de
 * Inicio sigue siendo la vía y nada falla.
 */
class NotificadorStock(private val context: Context) {
    private var niveles: Map<String, NivelStock>? = null

    /** Llamar con cada lectura del catálogo proyectado (B + P): cubre operaciones locales y pulls. */
    fun alCambiarCatalogo(productos: List<ProductoProyectado>) {
        val observados = productos.map {
            StockObservado(it.producto.id, it.producto.nombre, it.stockProyectado, it.producto.stockMinimo, it.producto.activo)
        }
        val r = AlertasStock.detectar(niveles, observados)
        niveles = r.niveles
        r.cruces.forEach(::mostrar)
    }

    fun puedeNotificar(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    @android.annotation.SuppressLint("MissingPermission") // puedeNotificar() lo comprueba y se captura SecurityException
    private fun mostrar(c: CruceStock) {
        if (!puedeNotificar()) return
        crearCanal()
        val abrir = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val (titulo, texto) = textos(c)
        val n = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(c.id.hashCode(), n) } // SecurityException si se revocó justo ahora
    }

    private fun crearCanal() {
        val admin = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (admin.getNotificationChannel(CANAL) == null) {
            admin.createNotificationChannel(NotificationChannel(CANAL, "Alertas de stock", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    companion object {
        const val CANAL = "stock"

        fun textos(c: CruceStock): Pair<String, String> = when (c.nivel) {
            NivelStock.AGOTADO -> "Producto agotado" to "${c.nombre}: sin stock."
            else -> "Stock bajo el mínimo" to "${c.nombre}: quedan ${c.stock} (mínimo ${c.minimo})."
        }
    }
}
