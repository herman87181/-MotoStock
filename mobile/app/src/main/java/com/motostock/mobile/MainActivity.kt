package com.motostock.mobile

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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
                Surface(modifier = Modifier.fillMaxSize()) { Raiz() }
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

private data class Destino(val ruta: String, val titulo: String, val icono: String)

private val DESTINOS = listOf(
    Destino("inicio", "Inicio", "⌂"),
    Destino("productos", "Productos", "▦"),
    Destino("escanear", "Escanear", "⌁"),
    Destino("ventas", "Ventas", "S/"),
    Destino("mas", "Más", "⋯"),
)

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
    val ir: (String) -> Unit = { ruta ->
        nav.navigate(ruta) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                DESTINOS.forEach { d ->
                    NavigationBarItem(
                        selected = actual?.destination?.route == d.ruta,
                        onClick = { ir(d.ruta) },
                        // Glifo de texto: evita depender de material-icons; la etiqueta siempre acompaña.
                        icon = { Text(d.icono, style = MaterialTheme.typography.titleMedium) },
                        label = { Text(d.titulo) },
                    )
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
