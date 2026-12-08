package com.motostock.mobile.ui.pantallas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.motostock.mobile.escaner.VistaLectorQr
import com.motostock.mobile.ui.ModeloApp
import com.motostock.mobile.ui.fechaLima

/**
 * Vinculación PC ↔ móvil (AC-26). El QR solo contiene el token de un solo uso que
 * genera la PC; confirmarlo no concede autoridad comercial ni cambia el control.
 */
@Composable
fun PantallaVincular(modelo: ModeloApp, volver: () -> Unit) {
    var codigo by rememberSaveable { mutableStateOf("") }
    var escaneando by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        modelo.cargarDispositivos()
        modelo.cargarVinculacion()
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = volver) { Text("← Volver") }
        Text("Vincular con PC", style = MaterialTheme.typography.titleLarge)
        Text(
            "En la PC abre «Control», genera el código de vinculación y escanéalo aquí o escríbelo " +
                "a mano. Es de un solo uso y vence a los 5 minutos.",
            style = MaterialTheme.typography.bodyMedium,
        )
        modelo.vinculacion?.let { actual ->
            val nombrePc = modelo.dispositivos.firstOrNull { it.id == actual.desktop_id }?.nombre
                ?: actual.desktop_id
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Vinculado con $nombrePc", fontWeight = FontWeight.SemiBold)
                    Text("Desde ${fechaLima(actual.fecha)}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Si necesitas vincular otro móvil, revoca este vínculo en la PC.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        HorizontalDivider()
        OutlinedTextField(
            codigo,
            { codigo = it.trim() },
            label = { Text("Código de vinculación de la PC") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { modelo.confirmarVinculacion(codigo) },
                enabled = !modelo.confirmandoVinculacion && codigo.isNotBlank(),
            ) {
                Text(if (modelo.confirmandoVinculacion) "Confirmando…" else "Confirmar vínculo")
            }
            OutlinedButton(onClick = { escaneando = !escaneando }) {
                Text(if (escaneando) "Cerrar cámara" else "Escanear QR")
            }
        }
        modelo.errorVinculacion?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        if (escaneando) {
            Text(
                "Apunta la cámara al código QR de la PC. Esta cámara solo lee QR; no se usa para productos.",
                style = MaterialTheme.typography.bodySmall,
            )
            VistaLectorQr(Modifier.fillMaxWidth().height(320.dp)) { leido ->
                codigo = leido
                escaneando = false
                modelo.confirmarVinculacion(leido)
            }
        }
        HorizontalDivider()
        Text(
            "El lector remoto permite que la PC envíe códigos a este móvil. Cada lectura solo " +
                "transporta el código: no vende ni ajusta stock por sí sola.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
