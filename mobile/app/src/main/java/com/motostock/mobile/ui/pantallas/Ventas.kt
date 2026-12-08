package com.motostock.mobile.ui.pantallas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.motostock.mobile.datos.DetalleVentaEntidad
import com.motostock.mobile.datos.PagoVentaEntidad
import com.motostock.mobile.datos.RepositorioLocal
import com.motostock.mobile.datos.VentaEntidad
import com.motostock.mobile.dominio.Codigos
import com.motostock.mobile.dominio.Dinero
import com.motostock.mobile.dominio.ReglasVenta
import com.motostock.mobile.escaner.VistaEscaner
import com.motostock.mobile.ui.Aviso
import com.motostock.mobile.ui.ChipEstado
import com.motostock.mobile.ui.EstadoVacio
import com.motostock.mobile.ui.FilaValor
import com.motostock.mobile.ui.LineaCarrito
import com.motostock.mobile.ui.ModeloApp
import com.motostock.mobile.ui.Tarjeta
import com.motostock.mobile.ui.TituloSeccion
import com.motostock.mobile.ui.Tono
import com.motostock.mobile.ui.fechaLima
import com.motostock.mobile.ui.textoEstadoOperacion
import kotlinx.coroutines.launch

@Composable
fun PantallaVentas(modelo: ModeloApp) {
    var pestana by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(
            selectedTabIndex = pestana,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Tab(pestana == 0, { pestana = 0 }, text = { Text("Nueva venta") })
            Tab(pestana == 1, { pestana = 1 }, text = { Text("Historial") })
        }
        if (pestana == 0) PantallaPos(modelo) else PantallaHistorial(modelo)
    }
}

@Composable
private fun IconoMas(color: Color) {
    Canvas(Modifier.size(14.dp)) {
        val t = size.minDimension * 0.12f
        drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = t, cap = StrokeCap.Round)
        drawLine(color, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = t, cap = StrokeCap.Round)
    }
}

@Composable
private fun IconoMenos(color: Color) {
    Canvas(Modifier.size(14.dp)) {
        val t = size.minDimension * 0.12f
        drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = t, cap = StrokeCap.Round)
    }
}

@Composable
fun EditorLineas(modelo: ModeloApp, lineas: MutableList<LineaCarrito>, mostrarPrecio: Boolean) {
    lineas.forEach { l ->
        Card(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Row(Modifier.padding(10.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(l.producto.producto.nombre, fontWeight = FontWeight.SemiBold, maxLines = 2)
                    val detalle = if (mostrarPrecio) {
                        "${Dinero.formatear(l.producto.producto.precioVentaCentimos)} · stock ${l.producto.stockProyectado}"
                    } else {
                        "Stock actual ${l.producto.stockProyectado}"
                    }
                    Text(detalle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (mostrarPrecio && l.cantidad > l.producto.stockProyectado) {
                        Text("Stock insuficiente", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedIconButton(
                    onClick = { modelo.cambiarCantidad(lineas, l.producto.producto.id, l.cantidad - 1) },
                    modifier = Modifier.size(34.dp),
                ) { IconoMenos(LocalContentColor.current) }
                Text(
                    "${l.cantidad}",
                    Modifier.width(28.dp),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                )
                OutlinedIconButton(
                    onClick = { modelo.cambiarCantidad(lineas, l.producto.producto.id, l.cantidad + 1) },
                    modifier = Modifier.size(34.dp),
                ) { IconoMas(LocalContentColor.current) }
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
        OutlinedTextField(
            texto,
            { modelo.busqueda.value = it },
            placeholder = { Text("Buscar producto") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = { escaneando = !escaneando }) {
            Text(if (escaneando) "Cerrar" else "Escanear")
        }
    }
    if (escaneando) {
        Box(Modifier.fillMaxWidth().height(210.dp).clip(MaterialTheme.shapes.medium)) {
            VistaEscaner(Modifier.fillMaxSize()) { leido ->
                alcance.launch {
                    val p = modelo.buscarPorCodigo(Codigos.variantesEquivalentes(leido.codigo))
                    if (p == null) {
                        aviso = "Código ${leido.codigo} no registrado."
                    } else {
                        aviso = null
                        alElegir(p)
                    }
                }
            }
        }
    }
    aviso?.let { Aviso(it, Tono.PELIGRO) }
    if (texto.isNotBlank()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            productos.filter { it.producto.activo }.take(8).forEach { p ->
                Card(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            alElegir(p)
                            modelo.busqueda.value = ""
                        },
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(p.producto.nombre, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "Stock ${p.stockProyectado}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(Dinero.formatear(p.producto.precioVentaCentimos), fontWeight = FontWeight.Bold)
                    }
                }
            }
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
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            EstadoVacio(
                "Sin autoridad para vender",
                "Consulta el estado en Más → Dispositivos y control para activar o solicitar la autoridad.",
                icono = Icons.Filled.ShoppingCart,
            )
        }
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
    val diferencia = total != null && pagado != total
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SelectorProducto(modelo) { modelo.agregarAlCarrito(it) }
        if (modelo.carrito.isEmpty()) {
            EstadoVacio(
                "Carrito vacío",
                "Busca un producto por nombre o escanea su código para comenzar la venta.",
                icono = Icons.Filled.ShoppingCart,
            )
        } else {
            TituloSeccion("Productos") { Text("${modelo.carrito.size} línea(s)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            EditorLineas(modelo, modelo.carrito, mostrarPrecio = true)
        }
        Tarjeta {
            TituloSeccion("Resumen")
            FilaValor("Subtotal", Dinero.formatear(subtotal))
            OutlinedTextField(
                descuentoTexto, { descuentoTexto = it }, label = { Text("Descuento fijo (S/)") }, singleLine = true,
                isError = descuento == null || (descuento > subtotal),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            HorizontalDivider()
            FilaValor("Total", total?.let { Dinero.formatear(it) } ?: "—", destacado = true)
        }
        Tarjeta {
            TituloSeccion("Pagos")
            CampoImporte("Efectivo (S/)", efectivo) { efectivo = it }
            if (efectivo.isNotBlank()) CampoImporte("Efectivo recibido (S/)", recibido) { recibido = it }
            CampoImporte("Yape (S/)", yape) { yape = it }
            CampoImporte("Plin (S/)", plin) { plin = it }
            FilaValor("Pagado", Dinero.formatear(pagado))
            if (vuelto > 0) FilaValor("Vuelto", Dinero.formatear(vuelto), destacado = true)
        }
        if (total == 0L && modelo.carrito.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(totalCero, { totalCero = it })
                Text("Confirmo una venta de total cero")
            }
        }
        if (diferencia) Aviso("La suma de pagos debe igualar el total.", Tono.PELIGRO)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { modelo.descartarCarrito() },
                enabled = modelo.carrito.isNotEmpty() && !modelo.ocupado,
                modifier = Modifier.height(52.dp),
            ) { Text("Descartar") }
            Button(
                onClick = {
                    modelo.confirmarVenta(descuento ?: 0, pagos, totalCero) { r ->
                        resultado = r
                        descuentoTexto = ""; efectivo = ""; recibido = ""; yape = ""; plin = ""; totalCero = false
                    }
                },
                enabled = !modelo.ocupado && modelo.carrito.isNotEmpty() && total != null && total >= 0 && pagado == total,
                modifier = Modifier.weight(1f).height(52.dp),
            ) { Text(if (modelo.ocupado) "Guardando…" else "Confirmar venta") }
        }
    }
    resultado?.let { r ->
        AlertDialog(
            onDismissRequest = { resultado = null },
            confirmButton = { TextButton(onClick = { resultado = null }) { Text("Aceptar") } },
            title = { Text("Venta ${r.codigoVenta} registrada") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilaValor("Total", Dinero.formatear(r.total), destacado = true)
                    if (r.vuelto > 0) FilaValor("Vuelto", Dinero.formatear(r.vuelto), destacado = true)
                    Aviso("Guardada en este móvil; pendiente de sincronización con el servidor.", Tono.INFO)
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
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PantallaHistorial(modelo: ModeloApp) {
    val ventas by modelo.ventas.collectAsState()
    val operaciones by modelo.operaciones.collectAsState()
    val estadoPorOp = operaciones.associate { it.id to it.estado }
    var abierta by remember { mutableStateOf<VentaEntidad?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (ventas.isEmpty()) {
            item {
                EstadoVacio(
                    "Sin ventas recientes",
                    "Aquí aparecerán las ventas de los últimos 30 días.",
                    icono = Icons.Filled.ShoppingCart,
                )
            }
        }
        items(ventas, key = { it.id }) { v ->
            val (tono, texto) = when (v.estado) {
                "CONFIRMADA" -> Tono.EXITO to "Confirmada"
                "ANULADA" -> Tono.NEUTRO to "Anulada"
                "DEVUELTA_PARCIAL" -> Tono.AVISO to "Devuelta parcial"
                else -> Tono.NEUTRO to v.estado
            }
            Card(
                Modifier
                    .fillMaxWidth()
                    .clickable { abierta = v },
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(v.codigoVenta, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(Dinero.formatear(v.totalCentimos), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        fechaLima(v.fecha),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChipEstado(texto, tono)
                        val op = v.operacionId?.let { estadoPorOp[it] }
                        if (v.origenLocal || (op != null && op != "SINCRONIZADA")) {
                            ChipEstado(op?.let { textoEstadoOperacion(it) } ?: "Pendiente de sincronización", Tono.INFO)
                        }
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
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    fechaLima(v.fecha),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Tarjeta(relleno = 12.dp) {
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
                }
                if (pendienteSync) Aviso("Esta venta aún no se sincronizó con el servidor.", Tono.AVISO)
                Aviso(com.motostock.mobile.documentos.AVISO_NO_TRIBUTARIO, Tono.NEUTRO)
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
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Comprobante PDF") }
            }
        },
    )
}
