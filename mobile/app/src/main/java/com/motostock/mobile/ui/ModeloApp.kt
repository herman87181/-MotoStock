package com.motostock.mobile.ui

import android.app.Application
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.motostock.mobile.MotoStockApp
import com.motostock.mobile.datos.EstadoLocalEntidad
import com.motostock.mobile.datos.OperacionRechazada
import com.motostock.mobile.datos.ProductoProyectado
import com.motostock.mobile.datos.RepositorioLocal
import com.motostock.mobile.datos.ResumenCola
import com.motostock.mobile.datos.Sincronizador
import com.motostock.mobile.datos.TrabajoSync
import com.motostock.mobile.dominio.ReglasVenta
import com.motostock.mobile.red.ApiError
import com.motostock.mobile.red.CambioPasswordEntrada
import com.motostock.mobile.red.ConflictoItem
import com.motostock.mobile.red.DispositivoItem
import com.motostock.mobile.red.ReporteVentasDiarias
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** Línea del carrito: solo producto y cantidad; precio y stock salen del catálogo local. */
data class LineaCarrito(val producto: ProductoProyectado, val cantidad: Long)

/**
 * Estado de UI y acciones. Las mutaciones comerciales pasan por [RepositorioLocal]
 * (Room + cola) y luego se programa la sincronización; ninguna pantalla simula éxito.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ModeloApp(app: Application) : AndroidViewModel(app) {
    private val contenedor = (app as MotoStockApp).contenedor
    private val dao get() = contenedor.db.dao()
    private val repo get() = contenedor.repositorio
    private val sync get() = contenedor.sincronizador

    var haySesion by mutableStateOf(contenedor.haySesion)
        private set
    var ocupado by mutableStateOf(false)
        private set
    var mensaje by mutableStateOf<String?>(null)
    var urlApi by mutableStateOf(contenedor.urlApi)
        private set

    val estado: StateFlow<EstadoLocalEntidad?> = dao.observarEstado().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val resumen: StateFlow<ResumenCola> = dao.observarResumen().stateIn(viewModelScope, SharingStarted.Eagerly, ResumenCola(0, 0, 0))
    val busqueda = MutableStateFlow("")
    val productos = busqueda.flatMapLatest { dao.observarProductos(it.trim()) }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val categorias = dao.observarCategorias().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val ventas = dao.observarVentas().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val operaciones = dao.observarOperaciones(200).stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val conteosAbiertos = dao.observarConteosAbiertos().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // Carrito único del POS y lista de entrada multi-SKU.
    val carrito = mutableStateListOf<LineaCarrito>()
    val entrada = mutableStateListOf<LineaCarrito>()

    var conflictosServidor by mutableStateOf<List<ConflictoItem>>(emptyList())
        private set
    var dispositivos by mutableStateOf<List<DispositivoItem>>(emptyList())
        private set
    var reporte by mutableStateOf<ReporteVentasDiarias?>(null)
        private set

    private fun ejecutar(accion: suspend () -> Unit) {
        if (ocupado) return
        ocupado = true
        viewModelScope.launch {
            try {
                accion()
            } catch (e: ApiError) {
                mensaje = when {
                    e.esRed -> "Sin conexión con el servidor. Los datos locales se conservan."
                    e.codigo == "DEMASIADOS_INTENTOS" -> "Demasiados intentos. Espera ${e.reintentarEnSegundos ?: 60} s."
                    else -> e.message
                }
                if (e.estadoHttp == 401) haySesion = contenedor.haySesion
            } catch (e: OperacionRechazada) {
                mensaje = e.message
            } catch (e: Sincronizador.SyncError) {
                mensaje = e.message
            } catch (e: IllegalStateException) {
                mensaje = e.message
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mensaje = "Error inesperado: ${e.javaClass.simpleName}"
            } finally {
                ocupado = false
            }
        }
    }

    // ---------------- sesión
    fun iniciarSesion(usuario: String, password: String, nombreDispositivo: String) = ejecutar {
        val sesion = sync.iniciarSesion(usuario.trim(), password, nombreDispositivo.ifBlank { Build.MODEL ?: "Android" })
        haySesion = true
        TrabajoSync.programarPeriodico(getApplication())
        if (!sesion.usuario.debe_cambiar_password) sync.sincronizar()
    }

    fun cambiarPassword(actual: String, nueva: String) = ejecutar {
        contenedor.api.cambiarPassword(CambioPasswordEntrada(actual, nueva))
        val e = dao.estado()
        if (e != null) dao.guardarEstado(e.copy(debeCambiarPassword = false))
        mensaje = "Contraseña actualizada."
        sync.sincronizar()
    }

    fun cerrarSesion() = ejecutar {
        sync.cerrarSesion()
        haySesion = false
    }

    fun cambiarServidor(url: String) {
        try {
            contenedor.cambiarUrl(url)
            urlApi = contenedor.urlApi
        } catch (e: IllegalStateException) {
            mensaje = e.message
        }
    }

    fun sincronizarAhora() = ejecutar {
        val r = sync.sincronizar()
        mensaje = buildString {
            append("Sincronizado: ${r.enviadas} enviadas, ${r.gruposAplicados} grupos recibidos.")
            r.detenidaPor?.let { append(" Detenida por $it.") }
        }
    }

    // ---------------- control
    fun activarInicial() = ejecutar { sync.activarInicial(); mensaje = "Este móvil ahora tiene la autoridad." }

    fun tomarAutoridad() = ejecutar { sync.solicitarAutoridad(); mensaje = "Autoridad activada en este móvil." }

    fun cederA(pcId: String) = ejecutar {
        val c = sync.cederAutoridad(pcId)
        mensaje = "Transferencia: ${c.estado}. Completa la activación en la PC."
    }

    fun cancelarTransferencia(motivo: String) = ejecutar { sync.cancelarTransferencia(motivo); mensaje = "Transferencia cancelada." }

    fun cargarDispositivos() = ejecutar { dispositivos = contenedor.api.dispositivos() }

    fun cargarReporte() = ejecutar { reporte = contenedor.api.reporteDiario(null) }

    // ---------------- conflictos
    fun cargarConflictos() = ejecutar { conflictosServidor = contenedor.api.conflictos().items }

    fun resolver(conflictoId: String, accion: String, motivo: String, datos: JsonObject) = ejecutar {
        sync.resolverConflicto(conflictoId, accion, motivo, datos)
        conflictosServidor = contenedor.api.conflictos().items
        mensaje = "Resolución registrada."
    }

    // ---------------- catálogo
    suspend fun buscarPorCodigo(variantes: List<String>): ProductoProyectado? = dao.buscarPorCodigo(variantes)

    fun crearCategoria(nombre: String, alCrear: (String) -> Unit = {}) = ejecutar {
        val id = repo.crearCategoria(nombre, null)
        contenedor.programarSync()
        alCrear(id)
    }

    fun crearProducto(
        categoriaId: String, nombre: String, marca: String?, numeroParte: String?, precio: Long,
        stockInicial: Long, stockMinimo: Long?, codigos: List<RepositorioLocal.CodigoNuevo>, alCrear: () -> Unit,
    ) = ejecutar {
        repo.crearProducto(categoriaId, nombre, marca, numeroParte, null, precio, stockInicial, stockMinimo, codigos)
        contenedor.programarSync()
        mensaje = "Producto guardado localmente; pendiente de sincronización."
        alCrear()
    }

    // ---------------- POS
    fun agregarAlCarrito(p: ProductoProyectado) = agregar(carrito, p)

    fun agregarAEntrada(p: ProductoProyectado) = agregar(entrada, p)

    private fun agregar(lista: MutableList<LineaCarrito>, p: ProductoProyectado) {
        val i = lista.indexOfFirst { it.producto.producto.id == p.producto.id }
        if (i >= 0) lista[i] = lista[i].copy(cantidad = lista[i].cantidad + 1) else lista.add(LineaCarrito(p, 1))
    }

    fun cambiarCantidad(lista: MutableList<LineaCarrito>, productoId: String, cantidad: Long) {
        val i = lista.indexOfFirst { it.producto.producto.id == productoId }
        if (i < 0) return
        if (cantidad <= 0) lista.removeAt(i) else lista[i] = lista[i].copy(cantidad = cantidad)
    }

    /** Confirma una sola vez: el botón se deshabilita mientras [ocupado]. */
    fun confirmarVenta(
        descuento: Long,
        pagos: List<ReglasVenta.Pago>,
        confirmarTotalCero: Boolean,
        alConfirmar: (RepositorioLocal.ResultadoVenta) -> Unit,
    ) = ejecutar {
        val r = repo.registrarVenta(
            carrito.map { RepositorioLocal.ItemVenta(it.producto.producto.id, it.cantidad) },
            descuento, pagos, confirmarTotalCero,
        )
        carrito.clear()
        contenedor.programarSync()
        alConfirmar(r)
    }

    fun descartarCarrito() = carrito.clear()

    // ---------------- inventario
    fun confirmarEntrada(proveedor: String?, motivo: String?) = ejecutar {
        repo.registrarEntrada(entrada.map { RepositorioLocal.ItemVenta(it.producto.producto.id, it.cantidad) }, proveedor, motivo)
        entrada.clear()
        contenedor.programarSync()
        mensaje = "Entrada registrada; pendiente de sincronización."
    }

    fun iniciarConteo(tipo: String, ids: List<String>) = ejecutar {
        repo.iniciarConteo(tipo, ids)
        contenedor.programarSync()
    }

    fun registrarCuenta(conteoId: String, productoId: String, cantidad: Long?) = ejecutar {
        repo.registrarCuenta(conteoId, productoId, cantidad, null)
        contenedor.programarSync()
    }

    fun confirmarConteo(conteoId: String, motivo: String, aceptarNoContados: Boolean) = ejecutar {
        repo.confirmarConteo(conteoId, motivo, aceptarNoContados)
        contenedor.programarSync()
        mensaje = "Conteo confirmado; ajuste pendiente de sincronización."
    }

    fun cancelarConteo(conteoId: String) = ejecutar {
        repo.cancelarConteo(conteoId)
        contenedor.programarSync()
    }

    fun detallesConteo(conteoId: String) = dao.observarDetallesConteo(conteoId)

    suspend fun detalleVenta(id: String) = dao.detallesVenta(id) to dao.pagosVenta(id)

    suspend fun codigosDe(productoId: String) = dao.codigosDe(productoId)
}
