package com.motostock.mobile.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.motostock.mobile.MotoStockApp
import com.motostock.mobile.datos.EstadoLocalEntidad
import com.motostock.mobile.datos.OperacionEntidad
import com.motostock.mobile.datos.OperacionRechazada
import com.motostock.mobile.datos.ProductoProyectado
import com.motostock.mobile.datos.RepositorioLocal
import com.motostock.mobile.datos.ResumenCola
import com.motostock.mobile.datos.ServicioDevoluciones
import com.motostock.mobile.datos.Sincronizador
import com.motostock.mobile.datos.TrabajoSync
import com.motostock.mobile.dominio.Devoluciones
import com.motostock.mobile.dominio.Dinero
import com.motostock.mobile.dominio.ReglasVenta
import com.motostock.mobile.escaner.CodigoLeido
import com.motostock.mobile.escaner.EstadoLectorRemoto
import com.motostock.mobile.red.ApiError
import com.motostock.mobile.red.MotivoFin
import com.motostock.mobile.red.ReembolsoEntrada
import com.motostock.mobile.red.CambioPasswordEntrada
import com.motostock.mobile.red.ConflictoItem
import com.motostock.mobile.red.DispositivoItem
import com.motostock.mobile.red.ReporteVentasDiarias
import com.motostock.mobile.red.VinculacionRespuesta
import com.motostock.mobile.red.mensajeVinculacion
import com.motostock.mobile.seguridad.PinLocal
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

    // ---------------- tiempo real y escáner remoto
    val lector = contenedor.lector
    val estadoLector: StateFlow<EstadoLectorRemoto> = lector.estado
    val tiempoRealConectado: StateFlow<Boolean> = contenedor.tiempoReal.conectado

    init {
        contenedor.motivoOcupadoLector = {
            when {
                carrito.isNotEmpty() -> "CARRITO_ACTIVO"
                ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED ->
                    "SIN_PERMISO_CAMARA"
                else -> null
            }
        }
        viewModelScope.launch {
            contenedor.finTiempoReal.collect { motivo ->
                when (motivo) {
                    MotivoFin.SESION_REVOCADA, MotivoFin.NO_AUTENTICADO -> {
                        haySesion = false
                        mensaje = "El servidor cerró tu sesión. Las operaciones pendientes se conservan; inicia sesión de nuevo."
                    }
                    MotivoFin.PASSWORD_TEMPORAL -> mensaje = "Debes cambiar tu contraseña temporal."
                    MotivoFin.REEMPLAZADA -> mensaje = "Otra instancia de este dispositivo tomó la conexión en tiempo real."
                }
            }
        }
    }

    /** Lectura del lector remoto: solo se transporta el código; nada vende ni ajusta stock. */
    fun enviarLecturaRemota(leido: CodigoLeido) = lector.enviarLectura(leido)

    fun detenerLector() = lector.detener()

    fun reintentarLectura(id: String) = lector.reintentar(id)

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

    // ---------------- PIN local (solo UI; no concede autoridad)
    val bloqueada: StateFlow<Boolean> = contenedor.bloqueo.bloqueada
    var pinConfigurado by mutableStateOf(contenedor.pin.configurado)
        private set
    var inactividadPinMs by mutableStateOf(contenedor.inactividadPinMs)
        private set

    private fun refrescarPin() {
        pinConfigurado = contenedor.pin.configurado
        contenedor.bloqueo.alCambiarPin()
    }

    private fun textoResultadoPin(r: PinLocal.Resultado): String? = when (r) {
        PinLocal.Resultado.Correcto -> null
        is PinLocal.Resultado.Esperar -> "Demasiados intentos. Espera ${r.segundos} s."
        is PinLocal.Resultado.Incorrecto ->
            if (r.esperaSegundos > 0) "PIN incorrecto. Espera ${r.esperaSegundos} s." else "PIN incorrecto."
    }

    /** Devuelve null si se desbloqueó, o el mensaje a mostrar. */
    fun desbloquear(pin: String): String? = textoResultadoPin(contenedor.bloqueo.desbloquear(pin))

    fun bloquearAhora() = contenedor.bloqueo.bloquearAhora()

    fun configurarPin(pin: String, repetido: String) {
        when {
            contenedor.pin.configurado -> mensaje = "Ya hay un PIN; cámbialo con el actual."
            !PinLocal.esFormatoValido(pin) -> mensaje = "El PIN debe tener entre 4 y 8 dígitos."
            pin != repetido -> mensaje = "Los PIN no coinciden."
            else -> { contenedor.pin.configurar(pin); refrescarPin(); mensaje = "PIN configurado." }
        }
    }

    fun cambiarPin(actual: String, nuevo: String, repetido: String) {
        when {
            !PinLocal.esFormatoValido(nuevo) -> mensaje = "El PIN nuevo debe tener entre 4 y 8 dígitos."
            nuevo != repetido -> mensaje = "Los PIN no coinciden."
            else -> mensaje = textoResultadoPin(contenedor.pin.cambiar(actual, nuevo)) ?: "PIN cambiado."
        }
    }

    fun quitarPin(actual: String) {
        mensaje = textoResultadoPin(contenedor.pin.quitar(actual)) ?: "PIN quitado."
        refrescarPin()
    }

    /** "Olvidé mi PIN": se reautentica con la contraseña de la cuenta; no se borra la cola ni la sesión. */
    fun olvidePin(password: String) = ejecutar {
        val e = dao.estado()
        sync.iniciarSesion(e?.nombreUsuario ?: "", password, e?.nombreDispositivo ?: Build.MODEL ?: "Android")
        contenedor.pin.quitarSinVerificar()
        refrescarPin()
        mensaje = "PIN quitado. Puedes configurar uno nuevo."
    }

    fun cambiarInactividadPin(ms: Long) {
        contenedor.inactividadPinMs = ms
        inactividadPinMs = ms
    }

    // ---------------- sesión
    fun iniciarSesion(usuario: String, password: String, nombreDispositivo: String) = ejecutar {
        val sesion = sync.iniciarSesion(usuario.trim(), password, nombreDispositivo.ifBlank { Build.MODEL ?: "Android" })
        haySesion = true
        TrabajoSync.programarPeriodico(getApplication())
        contenedor.conectarTiempoReal()
        if (!sesion.usuario.debe_cambiar_password) sync.sincronizar()
    }

    fun cambiarPassword(actual: String, nueva: String) = ejecutar {
        contenedor.api.cambiarPassword(CambioPasswordEntrada(actual, nueva))
        val e = dao.estado()
        if (e != null) dao.guardarEstado(e.copy(debeCambiarPassword = false))
        mensaje = "Contraseña actualizada."
        contenedor.conectarTiempoReal()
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

    // ---------------- vinculación PC ↔ móvil (AC-26)
    var vinculacion by mutableStateOf<VinculacionRespuesta?>(null)
        private set
    var errorVinculacion by mutableStateOf<String?>(null)
        private set
    var confirmandoVinculacion by mutableStateOf(false)
        private set

    /** Vínculo activo, si ya existe (por ejemplo, tras reiniciar la app). */
    fun cargarVinculacion() {
        viewModelScope.launch {
            try {
                vinculacion = contenedor.api.vinculacionActual()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // La consulta es informativa: no debe romper la pantalla ni mostrar un falso error.
            }
        }
    }

    /** Confirma el token de un solo uso generado en la PC. No se muestra éxito sin respuesta del servidor. */
    fun confirmarVinculacion(token: String) {        val limpio = token.trim()
        if (limpio.length !in 20..256 || limpio.any { it.isWhitespace() }) {
            errorVinculacion = "El código no parece válido. Copia el código completo que muestra la PC."
            return
        }
        if (confirmandoVinculacion) return
        confirmandoVinculacion = true
        errorVinculacion = null
        viewModelScope.launch {
            try {
                vinculacion = contenedor.api.confirmarVinculacion(limpio)
                mensaje = "Vinculación confirmada. Ya puedes usar el lector remoto."
                contenedor.conectarTiempoReal()
            } catch (e: ApiError) {
                errorVinculacion = mensajeVinculacion(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorVinculacion = "No se pudo completar la vinculación: ${e.javaClass.simpleName}."
            } finally {
                confirmandoVinculacion = false
            }
        }
    }

    fun cargarReporte() = ejecutar { reporte = contenedor.api.reporteDiario(null) }

    // ---------------- operaciones de otra época (ADR-0003 C)
    val cantidadEpocaAnterior: StateFlow<Int> = dao.observarCantidadEpocaAnterior().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    var epocaAnterior by mutableStateOf<List<OperacionEntidad>>(emptyList())
        private set

    fun cargarEpocaAnterior() = viewModelScope.launch { epocaAnterior = sync.operacionesDeEpocaAnterior() }

    fun resellar(operacionId: String) = ejecutar {
        mensaje = if (sync.resellarOperacion(operacionId)) {
            "Operación vuelta a sellar con la época vigente; se enviará en la próxima sincronización."
        } else {
            "El servidor ya tenía esta operación: se adoptó su recibo y no se vuelve a sellar."
        }
        epocaAnterior = sync.operacionesDeEpocaAnterior()
        contenedor.programarSync()
    }

    fun declararNoOcurrida(operacionId: String, motivo: String, confirmarSinEfectoFisico: Boolean) = ejecutar {
        mensaje = if (sync.declararNoOcurrida(operacionId, motivo, confirmarSinEfectoFisico)) {
            "Operación declarada no ocurrida; se conserva el registro."
        } else {
            "El servidor ya tenía esta operación: se adoptó su recibo."
        }
        epocaAnterior = sync.operacionesDeEpocaAnterior()
    }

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

    // ---------------- edición de catálogo (offline, por la cola)
    fun editarProducto(id: String, cambios: RepositorioLocal.CambiosProducto, alGuardar: () -> Unit) = ejecutar {
        repo.editarProducto(id, cambios)
        contenedor.programarSync()
        mensaje = "Cambios guardados localmente; pendientes de sincronización."
        alGuardar()
    }

    fun cambiarActivoProducto(id: String, activar: Boolean, alGuardar: () -> Unit) = ejecutar {
        repo.cambiarActivoProducto(id, activar)
        contenedor.programarSync()
        mensaje = if (activar) "Producto activado (pendiente de sincronización)." else "Producto desactivado (pendiente de sincronización)."
        alGuardar()
    }

    fun asociarCodigo(productoId: String, codigo: String, formato: String, alGuardar: () -> Unit) = ejecutar {
        repo.asociarCodigo(productoId, codigo, formato)
        contenedor.programarSync()
        mensaje = "Código asociado (pendiente de sincronización)."
        alGuardar()
    }

    fun desactivarCodigo(codigoId: String, alGuardar: () -> Unit) = ejecutar {
        repo.desactivarCodigo(codigoId)
        contenedor.programarSync()
        mensaje = "Código desactivado (pendiente de sincronización)."
        alGuardar()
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

    // ---------------- devoluciones y anulaciones (solo online, solo con autoridad)
    var cargandoDevolucion by mutableStateOf(false)
        private set

    /** Carga la venta y lo ya devuelto; null con [mensaje] si no se puede devolver desde este equipo. */
    suspend fun prepararDevolucion(ventaId: String): ServicioDevoluciones.VentaDevolvible? {
        cargandoDevolucion = true
        return try {
            contenedor.devoluciones.preparar(ventaId)
        } catch (e: OperacionRechazada) {
            mensaje = e.message; null
        } catch (e: ApiError) {
            mensaje = if (e.esRed) "Sin conexión: las devoluciones requieren conexión con el servidor." else e.message; null
        } finally {
            cargandoDevolucion = false
        }
    }

    private suspend fun conAvisoDeIncertidumbre(accion: suspend () -> Unit) {
        try {
            accion()
        } catch (e: ApiError) {
            if (!e.esRed) throw e
            // Resultado incierto: reintentar con los mismos datos reutiliza la misma clave (un solo efecto).
            mensaje = "Sin respuesta del servidor: la operación puede haberse registrado. Reintenta con los mismos datos y se registrará una sola vez."
        }
    }

    fun devolver(
        ventaId: String, motivo: String, cantidades: Map<String, Devoluciones.Cantidades>, metodo: String, alRegistrar: () -> Unit,
    ) = ejecutar {
        conAvisoDeIncertidumbre {
            val r = contenedor.devoluciones.devolver(ventaId, motivo, cantidades) { importe ->
                if (importe > 0) listOf(ReembolsoEntrada(metodo, importe)) else emptyList()
            }
            mensaje = "Devolución registrada: ${Dinero.formatear(r.importe_total_centimos)} a reembolsar."
            alRegistrar()
            runCatching { sync.sincronizar() }
        }
    }

    fun anular(ventaId: String, motivo: String, danadas: Map<String, Long>, alRegistrar: () -> Unit) = ejecutar {
        conAvisoDeIncertidumbre {
            val r = contenedor.devoluciones.anular(ventaId, motivo, danadas)
            mensaje = "Venta anulada: ${Dinero.formatear(r.importe_total_centimos)} a reembolsar."
            alRegistrar()
            runCatching { sync.sincronizar() }
        }
    }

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
