package com.motostock.mobile.documentos

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Guarda el PDF en la caché privada y lo ofrece por el selector del sistema (sin envío automático). */
object Compartir {
    fun pdf(context: Context, nombreArchivo: String, escribir: (java.io.OutputStream) -> Unit, titulo: String) {
        val carpeta = File(context.cacheDir, "documentos").apply { mkdirs() }
        val archivo = File(carpeta, nombreArchivo.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        archivo.outputStream().use(escribir)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.archivos", archivo)
        val enviar = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(enviar, titulo).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
