package com.motostock.mobile.ui.pantallas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.motostock.mobile.escaner.EstadoLectura
import com.motostock.mobile.escaner.FaseLector
import com.motostock.mobile.escaner.Lectura
import com.motostock.mobile.escaner.VistaEscaner
import com.motostock.mobile.ui.ModeloApp

/**
 * Modo lector de la PC (docs/06). El éxito se muestra únicamente con el ACK de la PC;
 * una lectura sin ACK figura como pendiente o "sin confirmar". Esta pantalla no vende
 * ni ajusta stock.
 */
@Composable
fun PantallaLectorRemoto(modelo: ModeloApp) {
    val estado by modelo.estadoLector.collectAsState()
    val conectado by modelo.tiempoRealConectado.collectAsState()
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Lector para la PC", style = MaterialTheme.typography.headlineSmall)
        Text(
            when {
                estado.fase == FaseLector.PAUSADO || !conectado -> "Sin conexión con el servidor; esperando a que la PC reanude la sesión."
                else -> "Apunta al código. La PC decide qué hacer con cada lectura (${estado.contexto ?: "VENTA"})."
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        estado.aviso?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (estado.fase == FaseLector.ACTIVO) {
            Box(Modifier.fillMaxWidth().height(240.dp)) {
                VistaEscaner(Modifier.fillMaxSize()) { modelo.enviarLecturaRemota(it) }
            }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(estado.lecturas, key = { it.id }) { TarjetaLectura(it) { modelo.reintentarLectura(it.id) } }
        }
        OutlinedButton(onClick = { modelo.detenerLector() }, modifier = Modifier.fillMaxWidth()) { Text("Salir del modo lector") }
    }
}

@Composable
private fun TarjetaLectura(l: Lectura, reintentar: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(l.codigo, fontWeight = FontWeight.SemiBold)
            Text(
                when (l.estado) {
                    EstadoLectura.ENVIADA -> "Enviada; esperando la confirmación de la PC…"
                    EstadoLectura.CONFIRMADA -> "✓ Confirmada por la PC"
                    EstadoLectura.RECHAZADA -> "✗ ${l.mensaje ?: "Rechazada"}"
                    EstadoLectura.SIN_CONFIRMAR -> "Sin confirmar: ${l.mensaje ?: "no se agregó"}"
                },
                style = MaterialTheme.typography.bodySmall,
            )
            if (l.estado == EstadoLectura.SIN_CONFIRMAR) {
                Row { Button(onClick = reintentar) { Text("Reintentar") } }
            }
        }
    }
}
