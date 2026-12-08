package com.motostock.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

/** Tonos semánticos compartidos. El texto siempre acompaña al color. */
enum class Tono { EXITO, AVISO, PELIGRO, INFO, NEUTRO }

@Composable
fun coloresDeTono(tono: Tono): Pair<Color, Color> = when (tono) {
    Tono.EXITO -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    Tono.AVISO -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    Tono.PELIGRO -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    Tono.INFO -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    Tono.NEUTRO -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun ChipEstado(texto: String, tono: Tono = Tono.NEUTRO, modifier: Modifier = Modifier) {
    val (fondo, contenido) = coloresDeTono(tono)
    Row(
        modifier
            .background(fondo, CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(6.dp).background(contenido, CircleShape))
        Text(texto, style = MaterialTheme.typography.labelMedium, color = contenido, fontWeight = FontWeight.SemiBold)
    }
}

/** Tarjeta base del sistema visual: superficie plana, borde sutil y esquinas amplias. */
@Composable
fun Tarjeta(
    modifier: Modifier = Modifier,
    relleno: androidx.compose.ui.unit.Dp = 16.dp,
    contenido: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(relleno), verticalArrangement = Arrangement.spacedBy(10.dp), content = contenido)
    }
}

@Composable
fun TituloSeccion(texto: String, modifier: Modifier = Modifier, accion: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(texto, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        accion?.invoke()
    }
}

@Composable
fun Aviso(texto: String, tono: Tono = Tono.INFO, modifier: Modifier = Modifier) {
    val (fondo, contenido) = coloresDeTono(tono)
    Row(
        modifier
            .fillMaxWidth()
            .background(fondo, MaterialTheme.shapes.small)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.padding(top = 6.dp).size(6.dp).background(contenido, CircleShape))
        Text(texto, style = MaterialTheme.typography.bodySmall, color = contenido)
    }
}

@Composable
fun EstadoVacio(
    titulo: String,
    mensaje: String,
    modifier: Modifier = Modifier,
    icono: ImageVector = Icons.Filled.Info,
) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(56.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icono, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(titulo, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            mensaje,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** Métrica compacta para resúmenes (pendientes, conflictos, ventas del día). */
@Composable
fun TarjetaMetrica(
    etiqueta: String,
    valor: String,
    modifier: Modifier = Modifier,
    tono: Tono = Tono.NEUTRO,
) {
    val (fondo, contenido) = coloresDeTono(tono)
    Column(
        modifier
            .background(fondo, MaterialTheme.shapes.medium)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(etiqueta, style = MaterialTheme.typography.labelMedium, color = contenido.copy(alpha = 0.8f))
        Text(valor, style = MaterialTheme.typography.titleLarge, color = contenido, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun BannerEstado(estado: EstadoLocalEntidad?, resumen: ResumenCola) {
    val activo = estado?.estadoControl == EstadoLocal.ACTIVO.name
    val (fondo, contenido) = if (activo) {
        coloresDeTono(Tono.EXITO)
    } else {
        coloresDeTono(Tono.AVISO)
    }
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = fondo),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Autoridad de venta", style = MaterialTheme.typography.titleSmall, color = contenido)
                ChipEstado(if (activo) "Activa" else "Solo consulta", Tono.NEUTRO)
            }
            Text(textoAutoridad(estado), style = MaterialTheme.typography.bodyMedium, color = contenido)
            Text(
                "Última sincronización: " + (estado?.ultimaSyncMs?.let { fechaLima(it) } ?: "nunca") +
                    " · Pendientes: ${resumen.pendientes}",
                style = MaterialTheme.typography.bodySmall,
                color = contenido.copy(alpha = 0.85f),
            )
            if (resumen.conflictos > 0 || resumen.errores > 0) {
                ChipEstado(
                    "${resumen.conflictos} conflicto(s) · ${resumen.errores} error(es)",
                    Tono.PELIGRO,
                )
            }
            estado?.ultimoErrorSync?.let {
                Text("Último intento: $it", style = MaterialTheme.typography.bodySmall, color = contenido.copy(alpha = 0.85f))
            }
        }
    }
}

@Composable
fun FilaValor(etiqueta: String, valor: String, destacado: Boolean = false, color: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(
            etiqueta,
            style = if (destacado) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            valor,
            style = if (destacado) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
            fontWeight = if (destacado) FontWeight.Bold else FontWeight.Medium,
            color = color,
        )
    }
}
