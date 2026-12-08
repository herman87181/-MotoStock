package com.motostock.mobile.ui.pantallas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.motostock.mobile.escaner.EstadoLectura
import com.motostock.mobile.escaner.FaseLector
import com.motostock.mobile.escaner.Lectura
import com.motostock.mobile.escaner.VistaEscaner
import com.motostock.mobile.ui.Aviso
import com.motostock.mobile.ui.ChipEstado
import com.motostock.mobile.ui.EstadoVacio
import com.motostock.mobile.ui.ModeloApp
import com.motostock.mobile.ui.Tarjeta
import com.motostock.mobile.ui.Tono

/**
 * Modo lector de la PC (docs/06). El éxito se muestra únicamente con el ACK de la PC;
 * una lectura sin ACK figura como pendiente o "sin confirmar". Esta pantalla no vende
 * ni ajusta stock.
 */
@Composable
fun PantallaLectorRemoto(modelo: ModeloApp) {
    val estado by modelo.estadoLector.collectAsState()
    val conectado by modelo.tiempoRealConectado.collectAsState()
    val activo = estado.fase == FaseLector.ACTIVO && conectado
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Tarjeta {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Lector para la PC", style = MaterialTheme.typography.titleLarge)
                    Text(
                        estado.contexto ?: "Contexto: VENTA",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ChipEstado(if (activo) "Activo" else "En espera", if (activo) Tono.EXITO else Tono.AVISO)
            }
            Text(
                when {
                    estado.fase == FaseLector.PAUSADO || !conectado ->
                        "Sin conexión con el servidor; esperando a que la PC reanude la sesión."
                    else -> "Apunta al código. La PC decide qué hacer con cada lectura."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            estado.aviso?.let { Aviso(it, Tono.PELIGRO) }
        }
        if (estado.fase == FaseLector.ACTIVO) {
            Box(Modifier.fillMaxWidth().height(260.dp).clip(MaterialTheme.shapes.large)) {
                VistaEscaner(Modifier.fillMaxSize()) { modelo.enviarLecturaRemota(it) }
            }
        }
        Text(
            "Las lecturas no venden ni ajustan stock por sí solas.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (estado.lecturas.isEmpty()) {
                item {
                    EstadoVacio(
                        "Sin lecturas todavía",
                        "Los códigos escaneados aparecerán aquí con su confirmación de la PC.",
                        icono = Icons.Filled.List,
                    )
                }
            }
            items(estado.lecturas, key = { it.id }) { TarjetaLectura(it) { modelo.reintentarLectura(it.id) } }
        }
        OutlinedButton(onClick = { modelo.detenerLector() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Text("Salir del modo lector")
        }
    }
}

@Composable
private fun TarjetaLectura(l: Lectura, reintentar: () -> Unit) {
    val (tono, texto) = when (l.estado) {
        EstadoLectura.ENVIADA -> Tono.INFO to "Enviada; esperando confirmación…"
        EstadoLectura.CONFIRMADA -> Tono.EXITO to "Confirmada por la PC"
        EstadoLectura.RECHAZADA -> Tono.PELIGRO to "Rechazada"
        EstadoLectura.SIN_CONFIRMAR -> Tono.AVISO to "Sin confirmar"
    }
    Tarjeta(relleno = 12.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(l.codigo, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            ChipEstado(texto, tono)
        }
        when (l.estado) {
            EstadoLectura.CONFIRMADA -> Text("La PC aceptó esta lectura.", style = MaterialTheme.typography.bodySmall)
            EstadoLectura.RECHAZADA -> Aviso(l.mensaje ?: "Rechazada por la PC.", Tono.PELIGRO)
            EstadoLectura.SIN_CONFIRMAR -> Aviso("Sin confirmar: ${l.mensaje ?: "no se agregó"}", Tono.AVISO)
            EstadoLectura.ENVIADA -> Text("Esperando la confirmación de la PC…", style = MaterialTheme.typography.bodySmall)
        }
        if (l.estado == EstadoLectura.SIN_CONFIRMAR) {
            Button(onClick = reintentar, modifier = Modifier.fillMaxWidth()) { Text("Reintentar") }
        }
    }
}
