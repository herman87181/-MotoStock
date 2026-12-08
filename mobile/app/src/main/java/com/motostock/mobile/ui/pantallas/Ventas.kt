package com.motostock.mobile.ui.pantallas

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.motostock.mobile.datos.DetalleVentaEntidad
import com.motostock.mobile.datos.PagoVentaEntidad
import com.motostock.mobile.datos.RepositorioLocal
import com.motostock.mobile.datos.VentaEntidad
import com.motostock.mobile.dominio.Codigos
import com.motostock.mobile.dominio.Dinero
import com.motostock.mobile.dominio.ReglasVenta
import com.motostock.mobile.escaner.VistaEscaner
import com.motostock.mobile.ui.FilaValor
import com.motostock.mobile.ui.LineaCarrito
import com.motostock.mobile.ui.ModeloApp
import com.motostock.mobile.ui.fechaLima
import com.motostock.mobile.ui.textoEstadoOperacion
import kotlinx.coroutines.launch

@Composable
fun PantallaVentas(modelo: ModeloApp) {
    var pestana by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = pestana) {
            Tab(pestana == 0, { pestana = 0 }, text = { Text("Venta") })
            Tab(pestana == 1, { pestana = 1 }, text = { Text("Historial") })
        }
        if (pestana == 0) PantallaPos(modelo) else PantallaHistorial(modelo)
    }
}

@Composable
fun EditorLineas(modelo: ModeloApp, lineas: MutableList<LineaCarrito>, mostrarPrecio: Boolean) {
    lineas.forEach { l ->
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(8.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(l.producto.producto.nombre, fontWeight = FontWeight.SemiBold)
                    val detalle = if (mostrarPrecio) {
                        "${Dinero.formatear(l.producto.producto.precioVentaCentimos)} · stock ${l.producto.stockProyectado}"
                    } else {
                        "Stock actual ${l.producto.stockProyectado}"
                    }
                    Text(detalle, style = MaterialTheme.typography.bodySmall)
                    if (mostrarPrecio && l.cantidad > l.producto.stockProyectado) {
                        Text("Stock insuficiente", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                TextButton(onClick = { modelo.cambiarCantidad(lineas, l.producto.producto.id, l.cantidad - 1) }) { Text("−") }
                Text("${l.cantidad}", Modifier.width(40.dp), fontWeight = FontWeight.Bold)
                TextButton(onClick = { modelo.cambiarCantidad(lineas, l.producto.producto.id, l.cantidad + 1) }) { Text("+") }
            }
        }
    }
}

@Composable
fun SelectorProducto(modelo: ModeloApp, alElegir: (com.motostock.mobile.datos.ProductoProyectado) -> Unit) {
    val productos by modelo.productos.collectAsState()
    val texto by modelo.busqueda.collectAsState()
    val alcance = rememberCoroutineScope()
    var escaneando by remember { mutableStateOf(false) }
    var aviso by remember { mutableStateOf<String?>(null) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(texto, { modelo.busqueda.value = it }, label = { Text("Buscar producto") }, singleLine = true, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { escaneando = !escaneando }) { Text(if (escaneando) "Cerrar" else "Escanear") }
    }
    if (escaneando) {
        Box(Modifier.fillMaxWidth().height(200.dp)) {
            VistaEscaner(Modifier.fillMaxSize()) { leido ->
                alcance.launch {
                    val p = modelo.buscarPorCodigo(Codigos.variantesEquivalentes(leido.codigo))
                    if (p == null) aviso = "Código ${leido.codigo} no registrado." else { aviso = null; alElegir(p) }
                }
            }
        }
    }
    aviso?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (texto.isNotBlank()) {
        productos.filter { it.producto.activo }.take(8).forEach { p ->
            Text(
                "${p.producto.nombre} · ${Dinero.formatear(p.producto.precioVentaCentimos)} · stock ${p.stockProyectado}",
                Modifier.fillMaxWidth().clickable { alElegir(p); modelo.busqueda.value = "" }.padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun PantallaPos(modelo: ModeloApp) {
    val estado by modelo.estado.collectAsState()
    var descuentoTexto by rememberSaveable { mutableStateOf("") }
    var efectivo by rememberSaveable { mutableStateOf("") }
    var recibido by rememberSaveable { mutableStateOf("") }
    var yape by rememberSaveable { mutableStateOf("") }
    var plin by rememberSaveable { mutableStateOf("") }
    var totalCero by rememberSaveable { mutableStateOf(false) }
    var resultado by remember { mutableStateOf<RepositorioLocal.ResultadoVenta?>(null) }
    if (estado?.estadoControl != "ACTIVO") {
        Text(
            "Este móvil no tiene autoridad para vender. Consulta el estado en Más → Dispositivos y control.",
            Modifier.padding(16.dp),
        )
        return
    }
    val subtotal = modelo.carrito.sumOf { it.producto.producto.precioVentaCentimos * it.cantidad }
    val descuento = if (descuentoTexto.isBlank()) 0L else Dinero.parsear(descuentoTexto)
    val total = descuento?.let { subtotal - it }
    val pagos = buildList {
        Dinero.parsear(efectivo)?.takeIf { it > 0 }?.let { add(ReglasVenta.Pago("EFECTIVO", it, Dinero.parsear(recibido) ?: it)) }
        Dinero.parsear(yape)?.takeIf { it > 0 }?.let { add(ReglasVenta.Pago("YAPE", it)) }
        Dinero.parsear(plin)?.takeIf { it > 0 }?.let { add(ReglasVenta.Pago("PLIN", it)) }
    }
    val pagado = pagos.sumOf { it.importe }
    val vuelto = pagos.firstOrNull { it.metodo == "EFECTIVO" }?.let { (it.recibido ?: it.importe) - it.importe } ?: 0L
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SelectorProducto(modelo) { modelo.agregarAlCarrito(it) }
        if (modelo.carrito.isEmpty()) Text("Carrito vacío. Busca o escanea un producto.")
        EditorLineas(modelo, modelo.carrito, mostrarPrecio = true)
        HorizontalDivider()
        FilaValor("Subtotal", Dinero.formatear(subtotal))
        OutlinedTextField(
            descuentoTexto, { descuentoTexto = it }, label = { Text("Descuento fijo (S/)") }, singleLine = true,
            isError = descuento == null || (descuento > subtotal),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
        )
        FilaValor("Total", total?.let { Dinero.formatear(it) } ?: "—", destacado = true)
        Text("Pagos", style = MaterialTheme.typography.titleSmall)
        CampoImporte("Efectivo (S/)", efectivo) { efectivo = it }
        if (efectivo.isNotBlank()) CampoImporte("Efectivo recibido (S/)", recibido) { recibido = it }
        CampoImporte("Yape (S/)", yape) { yape = it }
        CampoImporte("Plin (S/)", plin) { plin = it }
        FilaValor("Pagado", Dinero.formatear(pagado))
        if (vuelto > 0) FilaValor("Vuelto", Dinero.formatear(vuelto), destacado = true)
        if (total == 0L && modelo.carrito.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(totalCero, { totalCero = it })
                Text("Confirmo una venta de total cero")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { modelo.descartarCarrito() }, enabled = modelo.carrito.isNotEmpty() && !modelo.ocupado) { Text("Descartar") }
            Button(
                onClick = {
                    modelo.confirmarVenta(descuento ?: 0, pagos, totalCero) { r ->
                        resultado = r
                        descuentoTexto = ""; efectivo = ""; recibido = ""; yape = ""; plin = ""; totalCero = false
                    }
                },
                enabled = !modelo.ocupado && modelo.carrito.isNotEmpty() && total != null && total >= 0 && pagado == total,
                modifier = Modifier.weight(1f),
            ) { Text(if (modelo.ocupado) "Guardando…" else "Confirmar venta") }
        }
        if (total != null && pagado != total && modelo.carrito.isNotEmpty()) {
            Text("La suma de pagos debe igualar el total.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
    resultado?.let { r ->
        AlertDialog(
            onDismissRequest = { resultado = null },
            confirmButton = { TextButton(onClick = { resultado = null }) { Text("Aceptar") } },
            title = { Text("Venta ${r.codigoVenta} registrada") },
            text = {
                Column {
                    Text("Total ${Dinero.formatear(r.total)}" + if (r.vuelto > 0) " · Vuelto ${Dinero.formatear(r.vuelto)}" else "")
                    Text("Guardada en este móvil; pendiente de sincronización con el servidor.")
                }
            },
        )
    }
}

@Composable
fun CampoImporte(etiqueta: String, valor: String, cambiar: (String) -> Unit) {
    OutlinedTextField(
        valor, cambiar, label = { Text(etiqueta) }, singleLine = true,
        isError = valor.isNotBlank() && Dinero.parsear(valor) == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PantallaHistorial(modelo: ModeloApp) {
    val ventas by modelo.ventas.collectAsState()
    val operaciones by modelo.operaciones.collectAsState()
    val estadoPorOp = operaciones.associate { it.id to it.estado }
    var abierta by remember { mutableStateOf<VentaEntidad?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ventas.isEmpty()) item { Text("Sin ventas en los últimos 30 días.") }
        items(ventas, key = { it.id }) { v ->
            Card(Modifier.fillMaxWidth().clickable { abierta = v }) {
                Column(Modifier.padding(12.dp)) {
                    FilaValor(v.codigoVenta, Dinero.formatear(v.totalCentimos), destacado = true)
                    Text("${fechaLima(v.fecha)} · ${v.estado}", style = MaterialTheme.typography.bodySmall)
                    val op = v.operacionId?.let { estadoPorOp[it] }
                    if (v.origenLocal || (op != null && op != "SINCRONIZADA")) {
                        Text(op?.let { textoEstadoOperacion(it) } ?: "Pendiente de sincronización", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    abierta?.let { v -> DialogoVenta(modelo, v) { abierta = null } }
}

/** "devolver" o "anular": diálogo de devoluciones (solo online, con la autoridad). */
private enum class AccionVenta { DEVOLVER, ANULAR }

@Composable
private fun DialogoVenta(modelo: ModeloApp, v: VentaEntidad, cerrar: () -> Unit) {
    var detalle by remember { mutableStateOf<Pair<List<DetalleVentaEntidad>, List<PagoVentaEntidad>>?>(null) }
    var accion by remember { mutableStateOf<AccionVenta?>(null) }
    val contexto = androidx.compose.ui.platform.LocalContext.current
    val operaciones by modelo.operaciones.collectAsState()
    val estadoOp = v.operacionId?.let { id -> operaciones.firstOrNull { it.id == id }?.estado }
    val pendienteSync = v.origenLocal || (estadoOp != null && estadoOp != "SINCRONIZADA")
    LaunchedEffect(v.id) { detalle = modelo.detalleVenta(v.id) }
    val devolvible = !v.origenLocal && (v.estado == "CONFIRMADA" || v.estado == "DEVUELTA_PARCIAL")
    accion?.let { a -> DialogoDevolucion(modelo, v, anular = a == AccionVenta.ANULAR) { accion = null; cerrar() } }
    AlertDialog(
        onDismissRequest = cerrar,
        confirmButton = { TextButton(onClick = cerrar) { Text("Cerrar") } },
        dismissButton = if (devolvible) {
            {
                Row {
                    TextButton(onClick = { accion = AccionVenta.DEVOLVER }) { Text("Devolver") }
                    if (v.estado == "CONFIRMADA") TextButton(onClick = { accion = AccionVenta.ANULAR }) { Text("Anular") }
                }
            }
        } else null,
        title = { Text("Venta ${v.codigoVenta}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(fechaLima(v.fecha))
                detalle?.first?.forEach { d ->
                    FilaValor("${d.cantidad} × ${d.nombreProducto}", Dinero.formatear(d.totalCentimos))
                }
                HorizontalDivider()
                FilaValor("Subtotal", Dinero.formatear(v.subtotalCentimos))
                if (v.descuentoCentimos > 0) FilaValor("Descuento", "-" + Dinero.formatear(v.descuentoCentimos))
                FilaValor("Total", Dinero.formatear(v.totalCentimos), destacado = true)
                detalle?.second?.forEach { p ->
                    FilaValor(p.metodo, Dinero.formatear(p.importeCentimos))
                    p.vueltoCentimos?.takeIf { it > 0 }?.let { FilaValor("Vuelto", Dinero.formatear(it)) }
                }
                Text(com.motostock.mobile.documentos.AVISO_NO_TRIBUTARIO, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(
                    enabled = detalle != null,
                    onClick = {
                        val (d, p) = detalle ?: return@OutlinedButton
                        val filas = com.motostock.mobile.documentos.Comprobante.filas(v, d, p, pendienteSync)
                        com.motostock.mobile.documentos.Compartir.pdf(
                            contexto, "comprobante-${v.codigoVenta}.pdf",
                            { com.motostock.mobile.documentos.GeneradorPdf.comprobante(filas, it) }, "Compartir comprobante",
                        )
                    },
                ) { Text("Comprobante PDF") }
            }
        },
    )
}
