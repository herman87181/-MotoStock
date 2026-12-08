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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.motostock.mobile.datos.CodigoEntidad
import com.motostock.mobile.datos.ProductoProyectado
import com.motostock.mobile.datos.RepositorioLocal
import com.motostock.mobile.dominio.Codigos
import com.motostock.mobile.dominio.Dinero
import com.motostock.mobile.escaner.VistaEscaner
import com.motostock.mobile.ui.BannerEstado
import com.motostock.mobile.ui.ModeloApp
import kotlinx.coroutines.launch

@Composable
fun PantallaInicio(modelo: ModeloApp, irAVenta: () -> Unit, irASync: () -> Unit) {
    val estado by modelo.estado.collectAsState()
    val resumen by modelo.resumen.collectAsState()
    val productos by modelo.productos.collectAsState()
    val agotados = productos.filter { it.producto.activo && it.stockProyectado == 0L }
    val bajos = productos.filter {
        val min = it.producto.stockMinimo
        it.producto.activo && min != null && it.stockProyectado in 1..min
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(estado?.nombreNegocio ?: "MotoStock", style = MaterialTheme.typography.headlineSmall) }
        item { BannerEstado(estado, resumen) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = irAVenta, enabled = estado?.estadoControl == "ACTIVO") { Text("Nueva venta") }
                OutlinedButton(onClick = { modelo.sincronizarAhora() }, enabled = !modelo.ocupado) { Text("Sincronizar") }
                TextButton(onClick = irASync) { Text("Detalle") }
            }
        }
        item { Text("Alertas de stock", style = MaterialTheme.typography.titleMedium) }
        if (agotados.isEmpty() && bajos.isEmpty()) item { Text("Sin productos agotados ni bajo mínimo.") }
        items(agotados, key = { "a" + it.producto.id }) { Text("Agotado · ${it.producto.nombre}", color = MaterialTheme.colorScheme.error) }
        items(bajos, key = { "b" + it.producto.id }) { Text("Bajo mínimo (${it.stockProyectado}) · ${it.producto.nombre}") }
    }
}

@Composable
fun FilaProducto(p: ProductoProyectado, alPulsar: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = alPulsar)) {
        Row(Modifier.padding(12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(p.producto.nombre, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(p.producto.codigoInterno, p.producto.marca, p.producto.numeroParte).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!p.producto.activo) Text("Inactivo", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                if (p.producto.origenLocal) Text("Alta local pendiente de sincronización", style = MaterialTheme.typography.bodySmall)
            }
            Column {
                Text(Dinero.formatear(p.producto.precioVentaCentimos), fontWeight = FontWeight.Bold)
                Text("Stock: ${p.stockProyectado}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun PantallaProductos(modelo: ModeloApp) {
    val productos by modelo.productos.collectAsState()
    val texto by modelo.busqueda.collectAsState()
    val estado by modelo.estado.collectAsState()
    var creando by rememberSaveable { mutableStateOf(false) }
    var detalle by remember { mutableStateOf<ProductoProyectado?>(null) }
    if (creando) {
        FormularioProducto(modelo) { creando = false }
        return
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(texto, { modelo.busqueda.value = it }, label = { Text("Buscar por nombre, código, marca o parte") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (estado?.estadoControl == "ACTIVO") Button(onClick = { creando = true }) { Text("Nuevo producto") }
        if (productos.isEmpty()) Text("No hay productos. Sincroniza para descargar el catálogo.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(productos, key = { it.producto.id }) { p -> FilaProducto(p) { detalle = p } }
        }
    }
    detalle?.let { p -> DialogoProducto(modelo, p) { detalle = null } }
}

@Composable
private fun DialogoProducto(modelo: ModeloApp, p: ProductoProyectado, cerrar: () -> Unit) {
    var codigos by remember { mutableStateOf<List<CodigoEntidad>>(emptyList()) }
    val estado by modelo.estado.collectAsState()
    val puede = estado?.estadoControl == "ACTIVO" && !modelo.ocupado
    var editando by remember { mutableStateOf(false) }
    var escaneando by remember { mutableStateOf(false) }
    val refrescar = { cerrar() }
    LaunchedEffect(p.producto.id, modelo.ocupado) { codigos = modelo.codigosDe(p.producto.id) }
    if (editando) {
        DialogoEditarProducto(modelo, p) { editando = false; refrescar() }
        return
    }
    AlertDialog(
        onDismissRequest = cerrar,
        confirmButton = { TextButton(onClick = cerrar) { Text("Cerrar") } },
        title = { Text(p.producto.nombre) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Código interno: ${p.producto.codigoInterno}")
                Text("Precio: ${Dinero.formatear(p.producto.precioVentaCentimos)}")
                Text("Stock proyectado: ${p.stockProyectado} (base sincronizada ${p.producto.stockBase})")
                p.producto.stockMinimo?.let { Text("Stock mínimo: $it") }
                if (!p.producto.activo) Text("Producto inactivo", color = MaterialTheme.colorScheme.error)
                HorizontalDivider()
                codigos.forEach { c ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${c.codigo} · ${c.formato} · ${c.tipo}" + if (!c.activo) " (inactivo)" else "", Modifier.weight(1f))
                        if (c.activo) TextButton(onClick = { modelo.desactivarCodigo(c.id) {} }, enabled = puede) { Text("Quitar") }
                    }
                }
                if (escaneando) {
                    Box(Modifier.fillMaxWidth().height(180.dp)) {
                        VistaEscaner(Modifier.fillMaxSize()) { leido ->
                            escaneando = false
                            modelo.asociarCodigo(p.producto.id, leido.codigo, leido.formato) {}
                        }
                    }
                }
                if (puede) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { editando = true }) { Text("Editar") }
                        OutlinedButton(onClick = { escaneando = !escaneando }) { Text(if (escaneando) "Cancelar" else "Asociar código") }
                    }
                    OutlinedButton(onClick = { modelo.cambiarActivoProducto(p.producto.id, !p.producto.activo, refrescar) }) {
                        Text(if (p.producto.activo) "Desactivar producto" else "Activar producto")
                    }
                } else {
                    Text("Editar requiere la autoridad de este móvil.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
    )
}

@Composable
private fun DialogoEditarProducto(modelo: ModeloApp, p: ProductoProyectado, cerrar: () -> Unit) {
    var nombre by remember { mutableStateOf(p.producto.nombre) }
    var marca by remember { mutableStateOf(p.producto.marca ?: "") }
    var parte by remember { mutableStateOf(p.producto.numeroParte ?: "") }
    var precio by remember { mutableStateOf(Dinero.formatear(p.producto.precioVentaCentimos).removePrefix("S/ ").replace(",", "")) }
    var minimo by remember { mutableStateOf(p.producto.stockMinimo?.toString() ?: "") }
    val precioNuevo = Dinero.parsear(precio)
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Editar producto") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(nombre, { nombre = it }, label = { Text("Nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(marca, { marca = it }, label = { Text("Marca") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(parte, { parte = it }, label = { Text("Número de parte") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(precio, { precio = it }, label = { Text("Precio (S/)") }, singleLine = true, isError = precioNuevo == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(minimo, { minimo = it.filter(Char::isDigit) }, label = { Text("Stock mínimo") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                Text("El stock no se edita aquí: cambia solo con movimientos.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(
                enabled = precioNuevo != null && nombre.isNotBlank() && !modelo.ocupado,
                onClick = {
                    val cambios = RepositorioLocal.CambiosProducto(
                        nombre = nombre.takeIf { it.trim() != p.producto.nombre },
                        marca = marca.takeIf { it.isNotBlank() && it.trim() != (p.producto.marca ?: "") },
                        numeroParte = parte.takeIf { it.isNotBlank() && it.trim() != (p.producto.numeroParte ?: "") },
                        precioCentimos = precioNuevo?.takeIf { it != p.producto.precioVentaCentimos },
                        stockMinimo = minimo.toLongOrNull()?.takeIf { it != p.producto.stockMinimo },
                    )
                    modelo.editarProducto(p.producto.id, cambios, cerrar)
                },
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = cerrar) { Text("Cancelar") } },
    )
}

@Composable
private fun FormularioProducto(modelo: ModeloApp, cerrar: () -> Unit) {
    val categorias by modelo.categorias.collectAsState()
    var categoriaId by rememberSaveable { mutableStateOf<String?>(null) }
    var nombre by rememberSaveable { mutableStateOf("") }
    var marca by rememberSaveable { mutableStateOf("") }
    var parte by rememberSaveable { mutableStateOf("") }
    var precio by rememberSaveable { mutableStateOf("") }
    var stock by rememberSaveable { mutableStateOf("0") }
    var minimo by rememberSaveable { mutableStateOf("") }
    var nuevaCategoria by rememberSaveable { mutableStateOf("") }
    var abierto by remember { mutableStateOf(false) }
    var escaneando by remember { mutableStateOf(false) }
    val codigos = remember { mutableStateListOf<RepositorioLocal.CodigoNuevo>() }
    val precioCentimos = Dinero.parsear(precio)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Nuevo producto", style = MaterialTheme.typography.titleLarge)
        Text("El código interno se genera con el prefijo de este equipo (Code 128).", style = MaterialTheme.typography.bodySmall)
        Box {
            OutlinedButton(onClick = { abierto = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Categoría: " + (categorias.firstOrNull { it.id == categoriaId }?.nombre ?: "elegir"))
            }
            DropdownMenu(expanded = abierto, onDismissRequest = { abierto = false }) {
                categorias.filter { it.activo }.forEach { c ->
                    DropdownMenuItem(text = { Text(c.nombre) }, onClick = { categoriaId = c.id; abierto = false })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(nuevaCategoria, { nuevaCategoria = it }, label = { Text("Nueva categoría") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { modelo.crearCategoria(nuevaCategoria) { categoriaId = it; nuevaCategoria = "" } }, enabled = nuevaCategoria.isNotBlank() && !modelo.ocupado) { Text("Crear") }
        }
        OutlinedTextField(nombre, { nombre = it }, label = { Text("Nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(marca, { marca = it }, label = { Text("Marca (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(parte, { parte = it }, label = { Text("Número de parte (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            precio, { precio = it }, label = { Text("Precio de venta (S/)") }, singleLine = true,
            isError = precio.isNotEmpty() && precioCentimos == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(stock, { stock = it.filter(Char::isDigit) }, label = { Text("Stock inicial") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(minimo, { minimo = it.filter(Char::isDigit) }, label = { Text("Stock mínimo (opcional)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
        Text("Códigos de fábrica", style = MaterialTheme.typography.titleSmall)
        codigos.forEach { c ->
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("${c.codigo} · ${c.formato}")
                TextButton(onClick = { codigos.remove(c) }) { Text("Quitar") }
            }
        }
        OutlinedButton(onClick = { escaneando = !escaneando }) { Text(if (escaneando) "Cerrar cámara" else "Escanear código de fábrica") }
        if (escaneando) {
            Box(Modifier.fillMaxWidth().height(220.dp)) {
                VistaEscaner(Modifier.fillMaxSize()) { leido ->
                    val variantes = Codigos.variantesEquivalentes(leido.codigo)
                    if (codigos.none { it.codigo in variantes }) codigos.add(RepositorioLocal.CodigoNuevo(leido.codigo, leido.formato))
                    escaneando = false
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = cerrar) { Text("Cancelar") }
            Button(
                onClick = {
                    modelo.crearProducto(
                        requireNotNull(categoriaId), nombre, marca, parte, requireNotNull(precioCentimos),
                        stock.toLongOrNull() ?: 0, minimo.toLongOrNull(), codigos.toList(), cerrar,
                    )
                },
                enabled = !modelo.ocupado && categoriaId != null && nombre.isNotBlank() && precioCentimos != null && precioCentimos > 0,
            ) { Text("Guardar") }
        }
    }
}

/** Escaneo: identifica el producto; la venta o el ingreso siempre requieren una acción explícita. */
@Composable
fun PantallaEscanear(modelo: ModeloApp, irAVenta: () -> Unit, irAInventario: () -> Unit) {
    val alcance = rememberCoroutineScope()
    val estado by modelo.estado.collectAsState()
    var encontrado by remember { mutableStateOf<ProductoProyectado?>(null) }
    var ultimo by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().height(280.dp)) {
            VistaEscaner(Modifier.fillMaxSize()) { leido ->
                ultimo = "${leido.codigo} (${leido.formato})"
                alcance.launch { encontrado = modelo.buscarPorCodigo(Codigos.variantesEquivalentes(leido.codigo)) }
            }
        }
        ultimo?.let { Text("Leído: $it", style = MaterialTheme.typography.bodySmall) }
        val p = encontrado
        if (ultimo != null && p == null) Text("Código no registrado en el catálogo local.")
        if (p != null) {
            FilaProducto(p) {}
            val puede = estado?.estadoControl == "ACTIVO"
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { modelo.agregarAlCarrito(p); irAVenta() }, enabled = puede && p.producto.activo) { Text("Agregar a venta") }
                OutlinedButton(onClick = { modelo.agregarAEntrada(p); irAInventario() }, enabled = puede) { Text("Agregar a ingreso") }
            }
        }
    }
}
