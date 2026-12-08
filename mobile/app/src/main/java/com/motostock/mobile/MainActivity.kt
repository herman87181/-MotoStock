package com.motostock.mobile

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.motostock.mobile.escaner.FaseLector
import com.motostock.mobile.ui.ModeloApp
import com.motostock.mobile.ui.pantallas.PantallaBloqueo
import com.motostock.mobile.ui.pantallas.PantallaCambioPassword
import com.motostock.mobile.ui.pantallas.PantallaConfiguracion
import com.motostock.mobile.ui.pantallas.PantallaControl
import com.motostock.mobile.ui.pantallas.PantallaEscanear
import com.motostock.mobile.ui.pantallas.PantallaEtiquetas
import com.motostock.mobile.ui.pantallas.PantallaInicio
import com.motostock.mobile.ui.pantallas.PantallaInventario
import com.motostock.mobile.ui.pantallas.PantallaLectorRemoto
import com.motostock.mobile.ui.pantallas.PantallaLogin
import com.motostock.mobile.ui.pantallas.PantallaMas
import com.motostock.mobile.ui.pantallas.PantallaProductos
import com.motostock.mobile.ui.pantallas.PantallaReporte
import com.motostock.mobile.ui.pantallas.PantallaSync
import com.motostock.mobile.ui.pantallas.PantallaVentas
import com.motostock.mobile.ui.pantallas.PantallaVincular
import com.motostock.mobile.ui.theme.MotoStockTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MotoStockTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Raiz() }
            }
        }
    }

    private val pedirNotificaciones =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* opcional: negar no cambia nada */ }

    override fun onStart() {
        super.onStart()
        val contenedor = (application as MotoStockApp).contenedor
        contenedor.bloqueo.alVolverAPrimerPlano()
        // La conexión en tiempo real y la cámara del lector solo viven en primer plano.
        contenedor.conectarTiempoReal()
        if (Build.VERSION.SDK_INT >= 33 && contenedor.haySesion && !contenedor.pidioNotificaciones) {
            contenedor.pidioNotificaciones = true
            pedirNotificaciones.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onStop() {
        super.onStop()
        val contenedor = (application as MotoStockApp).contenedor
        contenedor.bloqueo.alSalirDePrimerPlano()
        contenedor.desconectarTiempoReal()
    }

    override fun onResume() {
        super.onResume()
        // docs/07: sincronizar al abrir / volver al primer plano.
        val contenedor = (application as MotoStockApp).contenedor
        if (contenedor.haySesion) contenedor.programarSync()
    }
}

private data class Destino(val ruta: String, val titulo: String, val icono: ImageVector?)

private val DESTINOS = listOf(
    Destino("inicio", "Inicio", Icons.Filled.Home),
    Destino("productos", "Productos", Icons.Filled.List),
    Destino("escanear", "Escanear", null),
    Destino("ventas", "Ventas", Icons.Filled.ShoppingCart),
    Destino("mas", "Más", Icons.Filled.MoreVert),
)

private val TITULOS_SECUNDARIOS = mapOf(
    "inventario" to "Inventario",
    "control" to "Dispositivos y control",
    "vincular" to "Vincular con PC",
    "sync" to "Sincronización",
    "etiquetas" to "Etiquetas",
    "reporte" to "Reporte del día",
    "config" to "Configuración",
)

/** Icono de escaneo dibujado a mano: cuatro esquinas de visor y línea de lectura. */
@Composable
private fun IconoEscanear(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(24.dp)) {
        val grosor = size.minDimension * 0.1f
        val largo = size.minDimension * 0.32f
        val borde = grosor / 2
        fun esquina(x: Float, y: Float, dx: Float, dy: Float) {
            drawLine(color, Offset(x, y), Offset(x + dx, y), strokeWidth = grosor, cap = StrokeCap.Round)
            drawLine(color, Offset(x, y), Offset(x, y + dy), strokeWidth = grosor, cap = StrokeCap.Round)
        }
        esquina(borde, borde, largo, largo)
        esquina(size.width - borde, borde, -largo, largo)
        esquina(borde, size.height - borde, largo, -largo)
        esquina(size.width - borde, size.height - borde, -largo, -largo)
        drawLine(
            color,
            Offset(size.width * 0.22f, size.height / 2),
            Offset(size.width * 0.78f, size.height / 2),
            strokeWidth = grosor,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun EstadoCabecera(activo: Boolean) {
    val color = if (activo) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
    Canvas(Modifier.padding(end = 16.dp).size(10.dp)) { drawCircle(color) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Raiz(modelo: ModeloApp = viewModel()) {
    val estado by modelo.estado.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(modelo.mensaje) {
        modelo.mensaje?.let { snackbar.showSnackbar(it); modelo.mensaje = null }
    }
    if (!modelo.haySesion) {
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { p -> Box(Modifier.padding(p)) { PantallaLogin(modelo) } }
        return
    }
    val bloqueada by modelo.bloqueada.collectAsState()
    if (bloqueada) {
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { p -> Box(Modifier.padding(p)) { PantallaBloqueo(modelo) } }
        return
    }
    val lector by modelo.estadoLector.collectAsState()
    if (lector.fase != FaseLector.INACTIVO) {
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { p -> Box(Modifier.padding(p)) { PantallaLectorRemoto(modelo) } }
        return
    }
    if (estado?.debeCambiarPassword == true) {
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { p -> Box(Modifier.padding(p)) { PantallaCambioPassword(modelo) } }
        return
    }
    val nav = rememberNavController()
    val actual by nav.currentBackStackEntryAsState()
    val rutaActual = actual?.destination?.route ?: "inicio"
    val esPrincipal = DESTINOS.any { it.ruta == rutaActual }
    val titulo = when (rutaActual) {
        "inicio" -> estado?.nombreNegocio ?: "MotoStock"
        else -> DESTINOS.firstOrNull { it.ruta == rutaActual }?.titulo ?: TITULOS_SECUNDARIOS[rutaActual] ?: "MotoStock"
    }
    val subtitulo = if (rutaActual == "inicio") {
        "Panel del negocio"
    } else {
        estado?.nombreNegocio ?: "MotoStock"
    }
    val activo = estado?.estadoControl == "ACTIVO"
    val ir: (String) -> Unit = { ruta ->
        nav.navigate(ruta) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            titulo,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            subtitulo,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    if (!esPrincipal) {
                        IconButton(onClick = { nav.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                        }
                    }
                },
                actions = { EstadoCabecera(activo) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        },
        bottomBar = {
            if (esPrincipal) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        DESTINOS.forEach { d ->
                            NavigationBarItem(
                                selected = rutaActual == d.ruta,
                                onClick = { ir(d.ruta) },
                                icon = {
                                    if (d.icono != null) {
                                        Icon(d.icono, contentDescription = null)
                                    } else {
                                        IconoEscanear()
                                    }
                                },
                                label = { Text(d.titulo) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { relleno ->
        NavHost(nav, startDestination = "inicio", modifier = Modifier.padding(relleno)) {
            composable("inicio") { PantallaInicio(modelo, irAVenta = { ir("ventas") }, irASync = { nav.navigate("sync") }) }
            composable("productos") { PantallaProductos(modelo) }
            composable("escanear") { PantallaEscanear(modelo, irAVenta = { ir("ventas") }, irAInventario = { nav.navigate("inventario") }) }
            composable("ventas") { PantallaVentas(modelo) }
            composable("mas") { PantallaMas(modelo) { nav.navigate(it) } }
            composable("inventario") { PantallaInventario(modelo) }
            composable("control") { PantallaControl(modelo) }
            composable("vincular") { PantallaVincular(modelo) { nav.popBackStack() } }
            composable("sync") { PantallaSync(modelo) }
            composable("etiquetas") { PantallaEtiquetas(modelo) }
            composable("reporte") { PantallaReporte(modelo) }
            composable("config") { PantallaConfiguracion(modelo) }
        }
    }
}
