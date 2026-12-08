package com.motostock.mobile.ui.pantallas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.motostock.mobile.datos.CodigoEntidad
import com.motostock.mobile.datos.ProductoProyectado
import com.motostock.mobile.documentos.Compartir
import com.motostock.mobile.documentos.Etiquetas
import com.motostock.mobile.documentos.GeneradorPdf
import com.motostock.mobile.documentos.ItemEtiqueta
import com.motostock.mobile.dominio.Dinero
import com.motostock.mobile.ui.ModeloApp
import kotlinx.coroutines.launch

private class Seleccion(val producto: ProductoProyectado, val codigos: List<CodigoEntidad>, codigo: CodigoEntidad, cantidad: String) {
    var codigo by mutableStateOf(codigo)
    var cantidad by mutableStateOf(cantidad)
}

/** Etiquetas PDF A4 (24 por hoja). Se comparte el PDF por el selector del sistema; no hay impresión directa. */
@Composable
fun PantallaEtiquetas(modelo: ModeloApp) {
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    val elegidos = remember { mutableStateListOf<Seleccion>() }
    var aviso by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Etiquetas con código de barras", style = MaterialTheme.typography.titleMedium)
        Text(
            "Hoja A4 con 24 etiquetas. Imprime al 100 % de escala. La etiqueta no define el precio vigente: si el precio cambia, vuelve a imprimirla.",
            style = MaterialTheme.typography.bodySmall,
        )
        SelectorProducto(modelo) { p ->
            alcance.launch {
                val codigos = modelo.codigosDe(p.producto.id).filter { it.activo }
                if (codigos.isEmpty()) {
                    aviso = "${p.producto.nombre} no tiene códigos activos."
                } else if (elegidos.none { it.producto.producto.id == p.producto.id }) {
                    elegidos += Seleccion(p, codigos, codigos.firstOrNull { it.tipo == "INTERNO" } ?: codigos.first(), "1")
                    aviso = null
                }
            }
        }
        aviso?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        elegidos.toList().forEach { s ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${s.producto.producto.nombre} · ${Dinero.formatear(s.producto.producto.precioVentaCentimos)}", fontWeight = FontWeight.SemiBold)
                    s.codigos.forEach { c ->
                        val marcado = c.id == s.codigo.id
                        val texto = "${c.codigo} (${c.formato})"
                        if (marcado) Button(onClick = {}) { Text(texto) } else OutlinedButton(onClick = { s.codigo = c }) { Text(texto) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            s.cantidad, { s.cantidad = it.filter(Char::isDigit).take(3) }, label = { Text("Copias") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(110.dp),
                        )
                        TextButton(onClick = { elegidos.remove(s) }) { Text("Quitar") }
                    }
                }
            }
        }
        val items = elegidos.map { s ->
            val n = s.cantidad.toIntOrNull() ?: 0
            ItemEtiqueta(s.producto.producto.nombre, s.producto.producto.marca, s.codigo.codigo, s.codigo.formato, s.producto.producto.precioVentaCentimos, n)
        }
        val validas = items.isNotEmpty() && items.all { it.cantidad in 1..Etiquetas.CANTIDAD_MAXIMA_POR_ITEM }
        val total = items.sumOf { it.cantidad }
        Text("$total etiqueta(s) · ${Etiquetas.paginar(items.filter { it.cantidad in 1..Etiquetas.CANTIDAD_MAXIMA_POR_ITEM }).size} hoja(s)", style = MaterialTheme.typography.bodySmall)
        Button(
            onClick = { Compartir.pdf(contexto, "etiquetas.pdf", { GeneradorPdf.etiquetas(items, it) }, "Compartir etiquetas") },
            enabled = validas,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Generar PDF y compartir") }
    }
}
