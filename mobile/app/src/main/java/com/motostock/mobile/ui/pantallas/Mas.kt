package com.motostock.mobile.ui.pantallas

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.motostock.mobile.datos.OperacionEntidad
import com.motostock.mobile.dominio.Dinero
import com.motostock.mobile.dominio.stockCambioEnConteo
import com.motostock.mobile.red.ConflictoItem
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
import com.motostock.mobile.ui.fechaLima
import com.motostock.mobile.ui.textoEstadoOperacion
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private data class Acceso(
    val ruta: String,
    val titulo: String,
    val detalle: String,
    val icono: ImageVector,
)

@Composable
private fun FilaAcceso(acceso: Acceso, alPulsar: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = alPulsar).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(40.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.medium),
            contentAlignment = Alignment.Center,
        ) {
            Icon(acceso.icono, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(acceso.titulo, style = MaterialTheme.typography.titleSmall)
            Text(
                acceso.detalle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun GrupoAccesos(titulo: String, accesos: List<Acceso>, ir: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TituloSeccion(titulo)
        Tarjeta(relleno = 0.dp) {
            accesos.forEachIndexed { indice, acceso ->
                FilaAcceso(acceso) { ir(acceso.ruta) }
                if (indice != accesos.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
fun PantallaMas(modelo: ModeloApp, ir: (String) -> Unit) {
    val estado by modelo.estado.collectAsState()
    val activo = estado?.estadoControl == "ACTIVO"
    val operacion = listOf(
        Acceso("inventario", "Inventario", "Ingresos de mercadería y conteos", Icons.Filled.Add),
        Acceso("sync", "Sincronización", "Cola, conflictos y pendientes", Icons.Filled.Refresh),
        Acceso("reporte", "Reporte del día", "Ventas confirmadas por el servidor", Icons.Filled.DateRange),
    )
    val equipo = listOf(
        Acceso("control", "Dispositivos y control", "Autoridad de venta y equipos", Icons.Filled.Build),
        Acceso("vincular", "Vincular con PC", "Código QR de un solo uso", Icons.Filled.Share),
        Acceso("etiquetas", "Etiquetas", "PDF A4 con código de barras", Icons.Filled.List),
        Acceso("config", "Configuración", "Cuenta, contraseña y PIN", Icons.Filled.Settings),
    )
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Hola, ${estado?.nombreUsuario ?: "usuario"}",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Text(
                    estado?.nombreNegocio ?: "MotoStock",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                )
                Text(
                    if (activo) "Autoridad de venta activa" else "Solo consulta: sin autoridad de venta",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f),
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        GrupoAccesos("Operación", operacion, ir)
        GrupoAccesos("Equipo y configuración", equipo, ir)
        if (modelo.pinConfigurado) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TituloSeccion("Sesión")
                Tarjeta(relleno = 0.dp) {
                    FilaAcceso(Acceso("bloquear", "Bloquear ahora", "Protege la pantalla con tu PIN", Icons.Filled.Lock)) {
                        modelo.bloquearAhora()
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Inventario
@Composable
fun PantallaInventario(modelo: ModeloApp) {
    val estado by modelo.estado.collectAsState()
    val conteos by modelo.conteosAbiertos.collectAsState()
    var proveedor by rememberSaveable { mutableStateOf("") }
    var motivo by rememberSaveable { mutableStateOf("") }
    var conteoAbierto by rememberSaveable { mutableStateOf<String?>(null) }
    val puede = estado?.estadoControl == "ACTIVO"
    conteoAbierto?.let { id ->
        PantallaConteo(modelo, id) { conteoAbierto = null }
        return
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!puede) Aviso("Sin autoridad: el inventario solo se consulta.", Tono.AVISO)
        Tarjeta {
            TituloSeccion("Ingreso de mercadería")
            Text(
                "Agrega productos, revisa cantidades y confirma para actualizar el stock.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SelectorProducto(modelo) { modelo.agregarAEntrada(it) }
            if (modelo.entrada.isEmpty()) {
                Aviso("La lista de ingreso está vacía.", Tono.NEUTRO)
            } else {
                EditorLineas(modelo, modelo.entrada, mostrarPrecio = false)
            }
            OutlinedTextField(proveedor, { proveedor = it }, label = { Text("Proveedor (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(motivo, { motivo = it }, label = { Text("Motivo (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(
                onClick = { modelo.confirmarEntrada(proveedor, motivo); proveedor = ""; motivo = "" },
                enabled = puede && !modelo.ocupado && modelo.entrada.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) { Text("Registrar ingreso") }
        }
        TituloSeccion("Conteos abiertos")
        if (conteos.isEmpty()) {
            Aviso("No hay conteos abiertos. Inicia uno general o parcial.", Tono.NEUTRO)
        } else {
            conteos.forEach { c ->
                Card(
                    Modifier.fillMaxWidth().clickable { conteoAbierto = c.id },
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Conteo ${c.tipo.lowercase()}", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Iniciado ${fechaLima(c.iniciadoEn)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        ChipEstado(if (c.origenLocal) "Local" else "Sincronizado", if (c.origenLocal) Tono.INFO else Tono.EXITO)
                    }
                }
            }
        }
        Tarjeta {
            TituloSeccion("Nuevo conteo")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { modelo.iniciarConteo("GENERAL", emptyList()) },
                    enabled = puede && !modelo.ocupado,
                    modifier = Modifier.weight(1f),
                ) { Text("General") }
                OutlinedButton(
                    onClick = { modelo.iniciarConteo("PARCIAL", modelo.entrada.map { it.producto.producto.id }) },
                    enabled = puede && !modelo.ocupado && modelo.entrada.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) { Text("Parcial") }
            }
            Text(
                "El conteo parcial usa los productos de la lista de ingreso.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PantallaConteo(modelo: ModeloApp, conteoId: String, volver: () -> Unit) {
    val detalles by modelo.detallesConteo(conteoId).collectAsState(emptyList())
    val productos by modelo.productos.collectAsState()
    val nombres = productos.associate { it.producto.id to it.producto.nombre }
    val stockActual = productos.associate { it.producto.id to it.stockProyectado }
    val desviados = detalles.filter { d ->
        stockCambioEnConteo(d.stockEsperado, stockActual[d.productoId])
    }
    var motivo by rememberSaveable { mutableStateOf("") }
    var aceptarNoContados by rememberSaveable { mutableStateOf(false) }
    var editando by remember { mutableStateOf<String?>(null) }
    var cantidad by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OutlinedButton(onClick = volver) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Volver al inventario")
            }
        }
        item {
            Tarjeta {
                TituloSeccion("Conteo físico")
                Text(
                    "Toca un producto para registrar la cantidad contada. El ajuste se calcula al confirmar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(detalles, key = { it.productoId }) { d ->
            val actual = stockActual[d.productoId]
            val cambio = stockCambioEnConteo(d.stockEsperado, actual)
            Card(
                Modifier
                    .fillMaxWidth()
                    .clickable { editando = d.productoId; cantidad = d.cantidadContada?.toString() ?: "" },
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(nombres[d.productoId] ?: d.productoId, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Esperado ${d.stockEsperado}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (cambio) {
                            Text(
                                "Stock actual $actual: cambió desde el último registro",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    ChipEstado(
                        d.cantidadContada?.toString() ?: "sin contar",
                        if (d.cantidadContada == null) Tono.NEUTRO else Tono.EXITO,
                    )
                }
            }
        }
        item {
            Tarjeta {
                TituloSeccion("Confirmar ajuste")
                OutlinedTextField(motivo, { motivo = it }, label = { Text("Motivo del ajuste") }, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(aceptarNoContados, { aceptarNoContados = it })
                    Text("Omitir productos sin contar")
                }
                if (desviados.isNotEmpty()) {
                    Aviso(
                        "El stock de ${desviados.size} producto(s) cambió después de registrar el conteo. " +
                            "La base del ajuste se toma al guardar cada cantidad (H-22): vuelve a comprobar lo contado antes de confirmar.",
                        Tono.PELIGRO,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { modelo.cancelarConteo(conteoId); volver() }, enabled = !modelo.ocupado, modifier = Modifier.weight(1f)) {
                        Text("Cancelar")
                    }
                    Button(
                        onClick = { modelo.confirmarConteo(conteoId, motivo, aceptarNoContados); volver() },
                        enabled = !modelo.ocupado && motivo.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) { Text("Confirmar") }
                }
            }
        }
    }
    editando?.let { productoId ->
        AlertDialog(
            onDismissRequest = { editando = null },
            title = { Text(nombres[productoId] ?: "Producto") },
            text = {
                OutlinedTextField(
                    cantidad, { cantidad = it.filter(Char::isDigit) },
                    label = { Text("Cantidad contada") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                TextButton(onClick = { modelo.registrarCuenta(conteoId, productoId, cantidad.toLongOrNull()); editando = null }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { editando = null }) { Text("Cancelar") } },
        )
    }
}

// ---------------------------------------------------------------- Control
@Composable
fun PantallaControl(modelo: ModeloApp) {
    val estado by modelo.estado.collectAsState()
    val resumen by modelo.resumen.collectAsState()
    var motivo by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { modelo.cargarDispositivos() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BannerEstado(estado, resumen)
        Tarjeta {
            TituloSeccion("Este equipo")
            FilaValor("Nombre", estado?.nombreDispositivo ?: "—")
            FilaValor("Prefijo de código", estado?.prefijoCodigo ?: "—")
            FilaValor("Estado", if (estado?.estadoControl == "ACTIVO") "Autoridad activa" else "Solo consulta")
        }
        when (estado?.estadoControl) {
            "SIN_PERMISO" -> Tarjeta {
                TituloSeccion("Activar la autoridad")
                Text(
                    "Para vender sin conexión, este móvil necesita la autoridad. La activación inicial solo procede si nadie la tiene; " +
                        "si la tiene la PC, se solicita una transferencia.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { modelo.activarInicial() }, enabled = !modelo.ocupado, modifier = Modifier.weight(1f)) {
                        Text("Activación inicial")
                    }
                    OutlinedButton(onClick = { modelo.tomarAutoridad() }, enabled = !modelo.ocupado, modifier = Modifier.weight(1f)) {
                        Text("Solicitar a la PC")
                    }
                }
            }
            "ACTIVO" -> Tarjeta {
                TituloSeccion("Ceder a una PC")
                Text(
                    "El móvil congela nuevas ventas, envía todo lo pendiente y libera la autoridad.",
                    style = MaterialTheme.typography.bodySmall,
                )
                val pcs = modelo.dispositivos.filter { it.tipo == "DESKTOP" && it.activo }
                if (pcs.isEmpty()) Aviso("No hay PC activas disponibles.", Tono.NEUTRO)
                pcs.forEach { pc ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(pc.nombre, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(pc.estado_conexion, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(onClick = { modelo.cederA(pc.id) }, enabled = !modelo.ocupado) { Text("Ceder") }
                    }
                }
            }
            "CONGELADO", "LIBERADO" -> Tarjeta {
                TituloSeccion("Transferencia en curso")
                Text(
                    "Mientras el servidor siga en drenaje puede cancelarse; se emitirá una época nueva.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(motivo, { motivo = it }, label = { Text("Motivo de cancelación") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { modelo.sincronizarAhora() }, enabled = !modelo.ocupado, modifier = Modifier.weight(1f)) {
                        Text("Continuar")
                    }
                    OutlinedButton(onClick = { modelo.cancelarTransferencia(motivo) }, enabled = !modelo.ocupado, modifier = Modifier.weight(1f)) {
                        Text("Cancelar")
                    }
                }
            }
            "ACTIVACION_PENDIENTE" -> Tarjeta {
                TituloSeccion("Activación pendiente")
                Text(
                    "La activación se envió; se confirma consultando al servidor. No se asume el permiso hasta la confirmación.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = { modelo.sincronizarAhora() }, enabled = !modelo.ocupado, modifier = Modifier.fillMaxWidth()) {
                    Text("Consultar")
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TituloSeccion("Dispositivos")
            TextButton(onClick = { modelo.cargarDispositivos() }) { Text("Actualizar") }
        }
        if (modelo.dispositivos.isEmpty()) {
            Aviso("Sin dispositivos registrados todavía.", Tono.NEUTRO)
        } else {
            modelo.dispositivos.forEach { d ->
                Tarjeta(relleno = 14.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(d.nombre, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${d.tipo} · ${d.ultima_conexion?.let { fechaLima(it) } ?: "sin conexión"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        ChipEstado(
                            d.estado_conexion,
                            if (d.estado_conexion.contains("LINEA", true)) Tono.EXITO else Tono.NEUTRO,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Sync y conflictos
@Composable
fun PantallaSync(modelo: ModeloApp) {
    val estado by modelo.estado.collectAsState()
    val resumen by modelo.resumen.collectAsState()
    val operaciones by modelo.operaciones.collectAsState()
    var resolviendo by remember { mutableStateOf<ConflictoItem?>(null) }
    val enEpocaAnterior by modelo.cantidadEpocaAnterior.collectAsState()
    LaunchedEffect(resumen.conflictos) { if (resumen.conflictos > 0) modelo.cargarConflictos() }
    LaunchedEffect(enEpocaAnterior) { modelo.cargarEpocaAnterior() }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { BannerEstado(estado, resumen) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TarjetaMetrica("Pendientes", resumen.pendientes.toString(), Modifier.weight(1f), if (resumen.pendientes > 0) Tono.AVISO else Tono.EXITO)
                TarjetaMetrica("Conflictos", resumen.conflictos.toString(), Modifier.weight(1f), if (resumen.conflictos > 0) Tono.PELIGRO else Tono.EXITO)
                TarjetaMetrica("Errores", resumen.errores.toString(), Modifier.weight(1f), if (resumen.errores > 0) Tono.PELIGRO else Tono.EXITO)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { modelo.sincronizarAhora() }, enabled = !modelo.ocupado, modifier = Modifier.weight(1f)) {
                    Text("Sincronizar ahora")
                }
                OutlinedButton(onClick = { modelo.cargarConflictos() }, enabled = !modelo.ocupado, modifier = Modifier.weight(1f)) {
                    Text("Ver conflictos")
                }
            }
        }
        if (modelo.conflictosServidor.isNotEmpty()) item { TituloSeccion("Conflictos en el servidor") }
        items(modelo.conflictosServidor, key = { "c" + it.id }) { c ->
            Tarjeta {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(c.tipo_operacion, style = MaterialTheme.typography.titleSmall)
                    ChipEstado("Conflicto", Tono.PELIGRO)
                }
                Text(
                    "Secuencia ${c.secuencia_local ?: "—"} · época ${c.version_control}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("Motivo: ${c.error_codigo ?: "—"}")
                Text(
                    "Recibido: ${fechaLima(c.recibido_en)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(c.contenido.toString().take(400), style = MaterialTheme.typography.bodySmall)
                Button(onClick = { resolviendo = c }, enabled = estado?.estadoControl == "ACTIVO", modifier = Modifier.fillMaxWidth()) {
                    Text("Resolver")
                }
            }
        }
        if (modelo.epocaAnterior.isNotEmpty()) {
            item { TituloSeccion("Pendientes de otra época") }
            item {
                Aviso(
                    "Estas operaciones se hicieron en una época anterior y el servidor no las aceptó. Nunca tuvieron recibo. " +
                        "Decide una por una: volver a sellarla con la época vigente o declararla no ocurrida.",
                    Tono.AVISO,
                )
            }
            items(modelo.epocaAnterior, key = { "e" + it.id }) { op ->
                TarjetaEpocaAnterior(modelo, op, puedeDecidir = estado?.estadoControl == "ACTIVO")
            }
        }
        item { TituloSeccion("Cola local (más recientes primero)") }
        if (operaciones.isEmpty()) {
            item { Aviso("La cola local está vacía.", Tono.EXITO) }
        }
        items(operaciones, key = { it.id }) { op ->
            val (tono, icono) = when (op.estado) {
                "SINCRONIZADA" -> Tono.EXITO to Icons.Filled.CheckCircle
                "ERROR", "CONFLICTO" -> Tono.PELIGRO to Icons.Filled.Warning
                else -> Tono.AVISO to Icons.Filled.Refresh
            }
            Tarjeta(relleno = 14.dp) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(icono, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                        Text("#${op.secuenciaLocal} · ${op.tipo}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    ChipEstado("Época ${op.epoca}", Tono.NEUTRO)
                }
                Text(textoEstadoOperacion(op.estado), style = MaterialTheme.typography.bodySmall)
                Text(
                    "Intentos: ${op.intentos}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                op.errorMensaje?.let { Aviso(it, Tono.PELIGRO) }
            }
        }
    }
    resolviendo?.let { c -> DialogoResolucion(modelo, c) { resolviendo = null } }
}

/** Las tres acciones de ADR-0002; ninguna borra el original ni inventa stock. */
@Composable
private fun DialogoResolucion(modelo: ModeloApp, c: ConflictoItem, cerrar: () -> Unit) {
    var accion by remember { mutableStateOf("REGISTRAR_RECONCILIADA") }
    var motivo by remember { mutableStateOf("") }
    var reciboId by remember { mutableStateOf("") }
    var confirmarSinEfecto by remember { mutableStateOf(false) }
    val esComercial = c.tipo_operacion == "REGISTRAR_VENTA" || c.tipo_operacion == "ENTRADA"
    val datos: JsonObject? = when (accion) {
        "VINCULAR_RECIBO" -> reciboId.trim().takeIf { it.isNotEmpty() }?.let { JsonObject(mapOf("recibo_id" to JsonPrimitive(it))) }
        "REGISTRAR_RECONCILIADA" -> if (esComercial) JsonObject(emptyMap()) else JsonObject(mapOf("contenido" to c.contenido))
        else -> if (esComercial) {
            if (confirmarSinEfecto) JsonObject(mapOf("confirmar_sin_efecto_fisico" to JsonPrimitive(true))) else null
        } else {
            JsonObject(emptyMap())
        }
    }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Resolver ${c.tipo_operacion}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(
                    "REGISTRAR_RECONCILIADA" to "Registrar reconciliada (ocurrió; se registra con la base actual)",
                    "VINCULAR_RECIBO" to "Vincular a un recibo ya confirmado",
                    "DECLARAR_NO_OCURRIDA" to "Declarar que no ocurrió",
                ).forEach { (valor, texto) ->
                    Row(Modifier.clickable { accion = valor }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(accion == valor, { accion = valor })
                        Text(texto, Modifier.weight(1f))
                    }
                }
                if (accion == "VINCULAR_RECIBO") {
                    OutlinedTextField(reciboId, { reciboId = it }, label = { Text("ID del recibo") }, modifier = Modifier.fillMaxWidth())
                }
                if (accion == "DECLARAR_NO_OCURRIDA" && esComercial) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(confirmarSinEfecto, { confirmarSinEfecto = it })
                        Text("Confirmo que no hubo entrega ni cobro")
                    }
                }
                OutlinedTextField(motivo, { motivo = it }, label = { Text("Motivo (obligatorio)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                onClick = { datos?.let { modelo.resolver(c.id, accion, motivo, it) }; cerrar() },
                enabled = datos != null && motivo.isNotBlank() && !modelo.ocupado,
            ) { Text("Resolver") }
        },
        dismissButton = { TextButton(onClick = cerrar) { Text("Cancelar") } },
    )
}

// ---------------------------------------------------------------- Reporte y configuración
@Composable
fun PantallaReporte(modelo: ModeloApp) {
    LaunchedEffect(Unit) { modelo.cargarReporte() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Aviso("Requiere conexión; no incluye ventas locales aún no sincronizadas.", Tono.INFO)
        val r = modelo.reporte
        if (r == null) {
            EstadoVacio("Sin datos del día", "Conéctate y actualiza para consultar el resumen del servidor.", icono = Icons.Filled.DateRange)
        } else {
            Tarjeta {
                TituloSeccion("Resumen")
                FilaValor("Fecha", r.fecha)
                FilaValor("Ventas confirmadas", r.ventas_confirmadas.toString())
                FilaValor("Unidades", r.unidades_vendidas.toString())
                FilaValor("Bruto", Dinero.formatear(r.importe_bruto_centimos))
                FilaValor("Descuentos", Dinero.formatear(r.descuentos_centimos))
                FilaValor("Cobrado", Dinero.formatear(r.cobrado_centimos))
                FilaValor("Reembolsado", Dinero.formatear(r.reembolsado_centimos))
                HorizontalDivider()
                FilaValor("Neto", Dinero.formatear(r.neto_centimos), destacado = true, color = MaterialTheme.colorScheme.primary)
            }
            if (r.metodos.isNotEmpty()) {
                Tarjeta {
                    TituloSeccion("Por método de pago")
                    r.metodos.forEach { FilaValor(it.metodo, Dinero.formatear(it.neto_centimos)) }
                }
            }
        }
        OutlinedButton(onClick = { modelo.cargarReporte() }, modifier = Modifier.fillMaxWidth()) { Text("Actualizar") }
    }
}

@Composable
fun PantallaConfiguracion(modelo: ModeloApp) {
    val estado by modelo.estado.collectAsState()
    var actual by remember { mutableStateOf("") }
    var nueva by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Tarjeta {
            TituloSeccion("Cuenta")
            FilaValor("Usuario", estado?.nombreUsuario ?: "—")
            FilaValor("Negocio", estado?.nombreNegocio ?: "—")
            FilaValor("Servidor", modelo.urlApi)
        }
        Tarjeta {
            TituloSeccion("Cambiar contraseña")
            OutlinedTextField(actual, { actual = it }, label = { Text("Contraseña actual") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(nueva, { nueva = it }, label = { Text("Nueva contraseña") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            Button(
                onClick = { modelo.cambiarPassword(actual, nueva); actual = ""; nueva = "" },
                enabled = actual.isNotEmpty() && nueva.isNotEmpty() && !modelo.ocupado,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Guardar contraseña") }
        }
        Tarjeta {
            SeccionPin(modelo)
        }
        Tarjeta {
            TituloSeccion("Sesión")
            Text(
                "Cerrar sesión se bloquea si hay operaciones sin sincronizar o si este móvil tiene la autoridad.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = { modelo.cerrarSesion() }, enabled = !modelo.ocupado, modifier = Modifier.fillMaxWidth()) {
                Text("Cerrar sesión")
            }
        }
    }
}

@Composable
private fun TarjetaEpocaAnterior(modelo: ModeloApp, op: OperacionEntidad, puedeDecidir: Boolean) {
    var descartando by remember { mutableStateOf(false) }
    Tarjeta {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("#${op.secuenciaLocal} · ${op.tipo}", style = MaterialTheme.typography.titleSmall)
            ChipEstado("Época ${op.epoca}", Tono.AVISO)
        }
        Text("Hecha el ${fechaLima(op.fechaDispositivo)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        op.errorMensaje?.let { Aviso(it, Tono.PELIGRO) }
        if (!puedeDecidir) Aviso("Solo se puede decidir cuando este móvil tiene la autoridad activa.", Tono.AVISO)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { modelo.resellar(op.id) }, enabled = puedeDecidir && !modelo.ocupado, modifier = Modifier.weight(1f)) {
                Text("Volver a sellar")
            }
            OutlinedButton(onClick = { descartando = true }, enabled = puedeDecidir && !modelo.ocupado, modifier = Modifier.weight(1f)) {
                Text("No ocurrió")
            }
        }
    }
    if (descartando) {
        var motivo by remember { mutableStateOf("") }
        var confirmo by remember { mutableStateOf(false) }
        val comercial = op.tipo == "REGISTRAR_VENTA" || op.tipo == "ENTRADA"
        AlertDialog(
            onDismissRequest = { descartando = false },
            title = { Text("Declarar no ocurrida") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("La operación se conserva en el registro, pero sin efecto. Otras operaciones que dependan de ella pueden fallar.")
                    OutlinedTextField(motivo, { motivo = it }, label = { Text("Motivo") }, modifier = Modifier.fillMaxWidth())
                    if (comercial) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(confirmo, { confirmo = it })
                            Text("Confirmo que no hubo venta ni ingreso físico.")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { modelo.declararNoOcurrida(op.id, motivo, confirmo); descartando = false },
                    enabled = motivo.isNotBlank() && (!comercial || confirmo),
                ) { Text("Declarar") }
            },
            dismissButton = { TextButton(onClick = { descartando = false }) { Text("Cancelar") } },
        )
    }
}

/** PIN local opcional: protege la pantalla; no sustituye el login ni da autoridad de escritura. */
@Composable
private fun SeccionPin(modelo: ModeloApp) {
    var actual by remember { mutableStateOf("") }
    var nuevo by remember { mutableStateOf("") }
    var repetido by remember { mutableStateOf("") }
    val numerico = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
    val oculto = PasswordVisualTransformation()
    TituloSeccion("PIN de bloqueo")
    Text(
        "Bloquea la pantalla al volver a la app tras un tiempo sin usarla. No cierra la sesión, no borra la cola " +
            "y no da permiso para registrar operaciones.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (modelo.pinConfigurado) {
        OutlinedTextField(
            actual, { actual = it.filter(Char::isDigit).take(8) }, label = { Text("PIN actual") }, singleLine = true,
            visualTransformation = oculto, keyboardOptions = numerico, modifier = Modifier.fillMaxWidth(),
        )
    }
    OutlinedTextField(
        nuevo, { nuevo = it.filter(Char::isDigit).take(8) }, label = { Text("PIN nuevo (4 a 8 dígitos)") }, singleLine = true,
        visualTransformation = oculto, keyboardOptions = numerico, modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        repetido, { repetido = it.filter(Char::isDigit).take(8) }, label = { Text("Repite el PIN nuevo") }, singleLine = true,
        visualTransformation = oculto, keyboardOptions = numerico, modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (modelo.pinConfigurado) {
            Button(
                onClick = { modelo.cambiarPin(actual, nuevo, repetido); actual = ""; nuevo = ""; repetido = "" },
                enabled = actual.isNotEmpty() && nuevo.isNotEmpty(),
                modifier = Modifier.weight(1f),
            ) { Text("Cambiar PIN") }
            OutlinedButton(
                onClick = { modelo.quitarPin(actual); actual = ""; nuevo = ""; repetido = "" },
                enabled = actual.isNotEmpty(),
                modifier = Modifier.weight(1f),
            ) { Text("Quitar PIN") }
        } else {
            Button(
                onClick = { modelo.configurarPin(nuevo, repetido); nuevo = ""; repetido = "" },
                enabled = nuevo.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Configurar PIN") }
        }
    }
    if (modelo.pinConfigurado) {
        val opciones = listOf(0L to "Al salir", 60_000L to "1 minuto", 300_000L to "5 minutos")
        Text("Bloquear tras estar fuera de la app:", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            opciones.forEach { (ms, texto) ->
                if (modelo.inactividadPinMs == ms) {
                    Button(onClick = {}, modifier = Modifier.weight(1f)) { Text(texto) }
                } else {
                    OutlinedButton(onClick = { modelo.cambiarInactividadPin(ms) }, modifier = Modifier.weight(1f)) { Text(texto) }
                }
            }
        }
    }
}
