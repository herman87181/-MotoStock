package com.motostock.mobile.ui.pantallas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.motostock.mobile.datos.ServicioDevoluciones
import com.motostock.mobile.datos.VentaEntidad
import com.motostock.mobile.dominio.Devoluciones
import com.motostock.mobile.dominio.Dinero
import com.motostock.mobile.ui.FilaValor
import com.motostock.mobile.ui.ModeloApp

/**
 * Devolución (aptas y dañadas por línea) o anulación (todo vuelve; se indican las dañadas).
 * Importes con la fórmula del servidor; solo online y con la autoridad de este móvil.
 */
@Composable
fun DialogoDevolucion(modelo: ModeloApp, venta: VentaEntidad, anular: Boolean, cerrar: () -> Unit) {
    var base by remember { mutableStateOf<ServicioDevoluciones.VentaDevolvible?>(null) }
    var cargado by remember { mutableStateOf(false) }
    LaunchedEffect(venta.id) {
        base = modelo.prepararDevolucion(venta.id)
        cargado = true
    }
    val aptas = remember { mutableStateMapOf<String, String>() }
    val danadas = remember { mutableStateMapOf<String, String>() }
    var motivo by remember { mutableStateOf("") }
    var metodo by remember { mutableStateOf("EFECTIVO") }
    val numerico = KeyboardOptions(keyboardType = KeyboardType.Number)
    val titulo = (if (anular) "Anular venta " else "Devolver de ") + venta.codigoVenta

    val b = base
    if (b == null) {
        AlertDialog(
            onDismissRequest = cerrar,
            title = { Text(titulo) },
            text = { Text(if (cargado) "No se puede devolver esta venta desde aquí." else "Cargando devoluciones previas…") },
            confirmButton = { TextButton(onClick = cerrar) { Text("Cerrar") } },
        )
        return
    }
    fun numero(t: String?) = (t ?: "0").ifBlank { "0" }.toLongOrNull() ?: -1L

    var error: String? = null
    var calculo: Devoluciones.Calculo? = null
    val danadasMapa = b.detalles.associate { it.id to numero(danadas[it.id]) }
    try {
        val cantidades = if (anular) {
            Devoluciones.cantidadesDeAnulacion(b.lineas, b.previas, danadasMapa)
        } else {
            b.detalles.associate { it.id to Devoluciones.Cantidades(numero(aptas[it.id]), numero(danadas[it.id])) }
        }
        calculo = Devoluciones.calcular(b.lineas, b.previas, cantidades)
    } catch (e: Devoluciones.DevolucionInvalida) {
        error = e.message
    }
    val importe = calculo?.importeCentimos
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text(titulo) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (anular) "Vuelven todas las unidades pendientes. Indica cuántas llegaron dañadas (no vuelven al stock)."
                    else "Indica cuántas unidades vuelven aptas (reingresan al stock) y cuántas dañadas.",
                    style = MaterialTheme.typography.bodySmall,
                )
                b.detalles.forEach { d ->
                    val pendiente = b.pendiente(d.id)
                    Text("${d.nombreProducto} · vendidas ${d.cantidad} · pendientes $pendiente", fontWeight = FontWeight.SemiBold)
                    if (pendiente > 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!anular) OutlinedTextField(aptas[d.id] ?: "", { aptas[d.id] = it.filter(Char::isDigit) }, label = { Text("Aptas") }, singleLine = true, keyboardOptions = numerico, modifier = Modifier.width(110.dp))
                        OutlinedTextField(danadas[d.id] ?: "", { danadas[d.id] = it.filter(Char::isDigit) }, label = { Text("Dañadas") }, singleLine = true, keyboardOptions = numerico, modifier = Modifier.width(110.dp))
                    }
                }
                OutlinedTextField(motivo, { motivo = it }, label = { Text("Motivo (obligatorio)") }, modifier = Modifier.fillMaxWidth())
                HorizontalDivider()
                if (importe != null) FilaValor("Importe a reembolsar", Dinero.formatear(importe), destacado = true)
                if (!anular && (importe ?: 0) > 0) {
                    Text("Reembolsar por:", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("EFECTIVO", "YAPE", "PLIN").forEach { m ->
                            if (m == metodo) Button(onClick = {}) { Text(m) } else OutlinedButton(onClick = { metodo = m }) { Text(m) }
                        }
                    }
                }
                if (anular) Text("El reembolso sigue los métodos de pago originales.", style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(
                enabled = calculo != null && motivo.isNotBlank() && !modelo.ocupado,
                onClick = {
                    if (anular) modelo.anular(venta.id, motivo, danadasMapa.filterValues { it > 0 }, cerrar)
                    else modelo.devolver(
                        venta.id, motivo,
                        b.detalles.associate { it.id to Devoluciones.Cantidades(numero(aptas[it.id]), numero(danadas[it.id])) },
                        metodo, cerrar,
                    )
                },
            ) { Text(if (anular) "Anular venta" else "Registrar devolución") }
        },
        dismissButton = { TextButton(onClick = cerrar) { Text("Cancelar") } },
    )
}
