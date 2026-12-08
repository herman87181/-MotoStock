package com.motostock.mobile.ui.pantallas

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.motostock.mobile.datos.CodigoEntidad
import com.motostock.mobile.datos.ProductoProyectado
import com.motostock.mobile.datos.RepositorioLocal
import com.motostock.mobile.dominio.Codigos
import com.motostock.mobile.dominio.Dinero
import com.motostock.mobile.escaner.VistaEscaner
import com.motostock.mobile.ui.Aviso
import com.motostock.mobile.ui.BannerEstado
import com.motostock.mobile.ui.ChipEstado
import com.motostock.mobile.ui.EstadoVacio
import com.motostock.mobile.ui.FilaValor
import com.motostock.mobile.ui.ModeloApp
import com.motostock.mobile.ui.Tarjeta
import com.motostock.mobile.ui.TarjetaMetrica
import com.motostock.mobile.ui.TituloSeccion
import com.motostock.mobile.ui.Tono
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
    val activo = estado?.estadoControl == "ACTIVO"
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        if (activo) "Listo para vender" else "Modo consulta",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Text(
                        if (activo) "Registra ventas incluso sin conexión; se sincronizan solas."
                        else "Este móvil no tiene la autoridad de venta. Puedes consultar el catálogo y el historial.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                        Button(
                            onClick = irAVenta,
                            enabled = activo,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.onPrimary,
                                contentColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Icon(Icons.Filled.ShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("  Nueva venta")
                        }
                        OutlinedButton(
                            onClick = { modelo.sincronizarAhora() },
                            enabled = !modelo.ocupado,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onPrimary),
                            modifier = Modifier.height(48.dp),
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("  Sincronizar")
                        }
                    }
                }
            }
        }
        item { BannerEstado(estado, resumen) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TarjetaMetrica(
                    "Pendientes",
                    resumen.pendientes.toString(),
                    Modifier.weight(1f),
                    if (resumen.pendientes > 0) Tono.AVISO else Tono.EXITO,
                )
                TarjetaMetrica(
                    "Conflictos",
                    resumen.conflictos.toString(),
                    Modifier.weight(1f),
                    if (resumen.conflictos > 0) Tono.PELIGRO else Tono.EXITO,
                )
                TarjetaMetrica("Productos", productos.size.toString(), Modifier.weight(1f), Tono.INFO)
            }
        }
        item {
            TituloSeccion("Alertas de stock") {
                TextButton(onClick = irASync) { Text("Ver cola") }
            }
        }
        if (agotados.isEmpty() && bajos.isEmpty()) {
            item {
                Aviso("Sin productos agotados ni bajo mínimo. Todo el catálogo está en orden.", Tono.EXITO)
            }
        } else {
            item {
                Tarjeta(relleno = 6.dp) {
                    agotados.forEach { p ->
                        FilaAlerta(p.producto.nombre, "Agotado", Tono.PELIGRO)
                    }
                    bajos.forEach { p ->
                        FilaAlerta(
                            p.producto.nombre,
                            "Bajo mínimo · ${p.stockProyectado} de ${p.producto.stockMinimo}",
                            Tono.AVISO,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FilaAlerta(nombre: String, detalle: String, tono: Tono) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            if (tono == Tono.PELIGRO) Icons.Filled.Warning else Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp),
        )
        Text(nombre, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
        ChipEstado(detalle, tono)
    }
}

@Composable
private fun InicialProducto(nombre: String) {
    Box(
        Modifier
            .size(44.dp)
            .background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.medium),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            nombre.trim().take(1).uppercase().ifEmpty { "?" },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun FilaProducto(p: ProductoProyectado, alPulsar: () -> Unit) {
    val stock = p.stockProyectado
    val minimo = p.producto.stockMinimo
    val (tono, texto) = when {
        stock == 0L -> Tono.PELIGRO to "Agotado"
        minimo != null && stock <= minimo -> Tono.AVISO to "Bajo: $stock"
        else -> Tono.EXITO to "Stock: $stock"
    }
    Card(
        Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
            .clickable(onClick = alPulsar),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            Modifier.padding(12.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InicialProducto(p.producto.nombre)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(p.producto.nombre, fontWeight = FontWeight.SemiBold, maxLines = 2)
                Text(
                    listOfNotNull(p.producto.codigoInterno, p.producto.marca, p.producto.numeroParte).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChipEstado(texto, tono)
                    if (!p.producto.activo) ChipEstado("Inactivo", Tono.NEUTRO)
                    if (p.producto.origenLocal) ChipEstado("Local", Tono.INFO)
                }
            }
            Text(
                Dinero.formatear(p.producto.precioVentaCentimos),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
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
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            texto,
            { modelo.busqueda.value = it },
            placeholder = { Text("Nombre, código, marca o número de parte") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (estado?.estadoControl == "ACTIVO") {
            Button(onClick = { creando = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Nuevo producto")
            }
        }
        if (productos.isEmpty()) {
            EstadoVacio(
                "Catálogo vacío",
                "No hay productos locales. Sincroniza para descargar el catálogo del servidor.",
                icono = Icons.Filled.List,
            )
        } else {
            Text(
                "${productos.size} producto(s)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(productos, key = { it.producto.id }) { p -> FilaProducto(p) { detalle = p } }
            }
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
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Tarjeta(relleno = 12.dp) {
                    FilaValor("Código interno", p.producto.codigoInterno)
                    FilaValor("Precio", Dinero.formatear(p.producto.precioVentaCentimos))
                    FilaValor("Stock proyectado", p.stockProyectado.toString(), destacado = true)
                    Text(
                        "Base sincronizada: ${p.producto.stockBase}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    p.producto.stockMinimo?.let { FilaValor("Stock mínimo", it.toString()) }
                }
                if (!p.producto.activo) Aviso("Producto inactivo: no se vende.", Tono.PELIGRO)
                if (codigos.isNotEmpty()) {
                    TituloSeccion("Códigos")
                    codigos.forEach { c ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${c.codigo} · ${c.formato}", style = MaterialTheme.typography.bodySmall)
                                Text(
                                    c.tipo + if (!c.activo) " · inactivo" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (c.activo) TextButton(onClick = { modelo.desactivarCodigo(c.id) {} }, enabled = puede) { Text("Quitar") }
                        }
                    }
                }
                if (escaneando) {
                    Box(Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.medium)) {
                        VistaEscaner(Modifier.fillMaxSize()) { leido ->
                            escaneando = false
                            modelo.asociarCodigo(p.producto.id, leido.codigo, leido.formato) {}
                        }
                    }
                }
                if (puede) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { editando = true }, modifier = Modifier.weight(1f)) { Text("Editar") }
                        OutlinedButton(onClick = { escaneando = !escaneando }, modifier = Modifier.weight(1f)) {
                            Text(if (escaneando) "Cancelar" else "Asociar código")
                        }
                    }
                    OutlinedButton(
                        onClick = { modelo.cambiarActivoProducto(p.producto.id, !p.producto.activo, refrescar) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (p.producto.activo) "Desactivar producto" else "Activar producto")
                    }
                } else {
                    Aviso("Editar requiere la autoridad de este móvil.", Tono.AVISO)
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
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(nombre, { nombre = it }, label = { Text("Nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(marca, { marca = it }, label = { Text("Marca") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(parte, { parte = it }, label = { Text("Número de parte") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    precio, { precio = it }, label = { Text("Precio (S/)") }, singleLine = true,
                    isError = precioNuevo == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    minimo, { minimo = it.filter(Char::isDigit) }, label = { Text("Stock mínimo") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Aviso("El stock no se edita aquí: cambia solo con movimientos.", Tono.INFO)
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
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Nuevo producto", style = MaterialTheme.typography.headlineSmall)
        Text(
            "El código interno se genera con el prefijo de este equipo (Code 128).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Tarjeta {
            TituloSeccion("Clasificación")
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    nuevaCategoria, { nuevaCategoria = it }, label = { Text("Nueva categoría") },
                    singleLine = true, modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = { modelo.crearCategoria(nuevaCategoria) { categoriaId = it; nuevaCategoria = "" } },
                    enabled = nuevaCategoria.isNotBlank() && !modelo.ocupado,
                ) { Text("Crear") }
            }
        }
        Tarjeta {
            TituloSeccion("Datos del producto")
            OutlinedTextField(nombre, { nombre = it }, label = { Text("Nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(marca, { marca = it }, label = { Text("Marca (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(parte, { parte = it }, label = { Text("Número de parte (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        Tarjeta {
            TituloSeccion("Precio y stock")
            OutlinedTextField(
                precio, { precio = it }, label = { Text("Precio de venta (S/)") }, singleLine = true,
                isError = precio.isNotEmpty() && precioCentimos == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                stock, { stock = it.filter(Char::isDigit) }, label = { Text("Stock inicial") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                minimo, { minimo = it.filter(Char::isDigit) }, label = { Text("Stock mínimo (opcional)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Tarjeta {
            TituloSeccion("Códigos de fábrica")
            codigos.forEach { c ->
                Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("${c.codigo} · ${c.formato}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { codigos.remove(c) }) { Text("Quitar") }
                }
            }
            OutlinedButton(onClick = { escaneando = !escaneando }, modifier = Modifier.fillMaxWidth()) {
                Text(if (escaneando) "Cerrar cámara" else "Escanear código de fábrica")
            }
            if (escaneando) {
                Box(Modifier.fillMaxWidth().height(220.dp).clip(MaterialTheme.shapes.medium)) {
                    VistaEscaner(Modifier.fillMaxSize()) { leido ->
                        val variantes = Codigos.variantesEquivalentes(leido.codigo)
                        if (codigos.none { it.codigo in variantes }) codigos.add(RepositorioLocal.CodigoNuevo(leido.codigo, leido.formato))
                        escaneando = false
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = cerrar, modifier = Modifier.weight(0.4f).height(48.dp)) { Text("Cancelar") }
            Button(
                onClick = {
                    modelo.crearProducto(
                        requireNotNull(categoriaId), nombre, marca, parte, requireNotNull(precioCentimos),
                        stock.toLongOrNull() ?: 0, minimo.toLongOrNull(), codigos.toList(), cerrar,
                    )
                },
                enabled = !modelo.ocupado && categoriaId != null && nombre.isNotBlank() && precioCentimos != null && precioCentimos > 0,
                modifier = Modifier.weight(0.6f).height(48.dp),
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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            Modifier.fillMaxWidth().height(300.dp),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Box(Modifier.fillMaxSize()) {
                VistaEscaner(Modifier.fillMaxSize()) { leido ->
                    ultimo = "${leido.codigo} (${leido.formato})"
                    alcance.launch { encontrado = modelo.buscarPorCodigo(Codigos.variantesEquivalentes(leido.codigo)) }
                }
            }
        }
        Text(
            "Apunta al código de barras. Cada lectura solo identifica el producto.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ultimo?.let { Aviso("Última lectura: $it", Tono.INFO) }
        val p = encontrado
        if (ultimo != null && p == null) {
            Aviso("Código no registrado en el catálogo local.", Tono.PELIGRO)
        }
        if (p != null) {
            FilaProducto(p) {}
            val puede = estado?.estadoControl == "ACTIVO"
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { modelo.agregarAlCarrito(p); irAVenta() },
                    enabled = puede && p.producto.activo,
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Icon(Icons.Filled.ShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  A la venta")
                }
                OutlinedButton(
                    onClick = { modelo.agregarAEntrada(p); irAInventario() },
                    enabled = puede,
                    modifier = Modifier.weight(1f).height(48.dp),
                ) { Text("A ingreso") }
            }
            if (!puede) Aviso("Agregar a venta o ingreso requiere la autoridad de este móvil.", Tono.AVISO)
        } else if (ultimo == null) {
            EstadoVacio(
                "Todo listo para escanear",
                "Coloca el código dentro del recuadro. También puedes buscar el producto por nombre.",
                icono = Icons.Filled.Search,
            )
        }
    }
}
