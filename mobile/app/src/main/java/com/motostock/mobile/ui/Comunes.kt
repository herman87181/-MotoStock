package com.motostock.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.motostock.mobile.datos.EstadoLocalEntidad
import com.motostock.mobile.datos.EstadoOperacion
import com.motostock.mobile.datos.ResumenCola
import com.motostock.mobile.dominio.EstadoLocal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val ZONA_LIMA: ZoneId = ZoneId.of("America/Lima")
private val FORMATO_FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZONA_LIMA)

fun fechaLima(iso: String): String = runCatching { FORMATO_FECHA.format(Instant.parse(iso)) }.getOrDefault(iso)

fun fechaLima(ms: Long): String = FORMATO_FECHA.format(Instant.ofEpochMilli(ms))

/** Texto del estado de una operación: los colores nunca son el único indicador. */
fun textoEstadoOperacion(estado: String): String = when (estado) {
    EstadoOperacion.PENDIENTE -> "Pendiente de sincronización"
    EstadoOperacion.ENVIANDO -> "Enviando (resultado por confirmar)"
    EstadoOperacion.ACK_RECIBIDO -> "Recibida por el servidor"
    EstadoOperacion.SINCRONIZADA -> "Sincronizada"
    EstadoOperacion.ERROR -> "Error: requiere revisión"
    EstadoOperacion.CONFLICTO -> "Conflicto: requiere resolución"
    EstadoOperacion.NO_OCURRIDA -> "Declarada no ocurrida (sin efecto)"
    else -> estado
}

fun textoAutoridad(estado: EstadoLocalEntidad?): String = when (estado?.estadoControl?.let { EstadoLocal.valueOf(it) }) {
    EstadoLocal.ACTIVO -> "Autoridad activa en este móvil (época ${estado.epoca})"
    EstadoLocal.CONGELADO -> "Congelado: transferencia en curso"
    EstadoLocal.LIBERADO -> "Autoridad liberada; la PC debe activarla"
    EstadoLocal.ACTIVACION_PENDIENTE -> "Activación pendiente de confirmación"
    EstadoLocal.SIN_PERMISO, null -> "Sin autoridad: solo consulta"
}

@Composable
fun BannerEstado(estado: EstadoLocalEntidad?, resumen: ResumenCola) {
    val activo = estado?.estadoControl == EstadoLocal.ACTIVO.name
    val fondo = if (activo) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = fondo)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(textoAutoridad(estado), fontWeight = FontWeight.SemiBold)
            Text(
                "Última sincronización: " + (estado?.ultimaSyncMs?.let { fechaLima(it) } ?: "nunca") +
                    " · Pendientes: ${resumen.pendientes}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (resumen.conflictos > 0 || resumen.errores > 0) {
                Text(
                    "⚠ ${resumen.conflictos} conflicto(s), ${resumen.errores} error(es) por revisar",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            estado?.ultimoErrorSync?.let {
                Text("Último intento: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun FilaValor(etiqueta: String, valor: String, destacado: Boolean = false, color: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(etiqueta, style = MaterialTheme.typography.bodyMedium)
        Text(
            valor,
            style = if (destacado) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            fontWeight = if (destacado) FontWeight.Bold else FontWeight.Normal,
            color = color,
        )
    }
}
