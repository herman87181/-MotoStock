package com.motostock.mobile.datos

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.motostock.mobile.dominio.Devoluciones
import com.motostock.mobile.dominio.Devoluciones.Cantidades
import com.motostock.mobile.dominio.EstadoLocal
import com.motostock.mobile.dominio.ReglasVenta
import com.motostock.mobile.red.ApiError
import com.motostock.mobile.red.ReembolsoEntrada
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DevolucionesTest {
    private lateinit var db: BaseDatos
    private lateinit var servidor: ServidorFalso
    private lateinit var repo: RepositorioLocal
    private lateinit var sync: Sincronizador
    private lateinit var servicio: ServicioDevoluciones
    private val dao get() = db.dao()
    private val p1 = "00000000-0000-0000-0000-000000000001"
    private val p2 = "00000000-0000-0000-0000-000000000002"

    @Before
    fun preparar() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), BaseDatos::class.java).build()
        servidor = ServidorFalso().apply { producto(p1, 10); producto(p2, 10, 2000, "Pastillas") }
        repo = RepositorioLocal(db)
        sync = Sincronizador(db, servidor)
        servicio = ServicioDevoluciones(db, servidor)
        sync.iniciarSesion("dueno", "x", "Moto")
        sync.sincronizar()
        sync.activarInicial()
    }

    @After
    fun cerrar() = db.close()

    /** Vende 3 × p1 (S/ 15.00 c/u = 4500) y 1 × p2, y deja la venta sincronizada. */
    private suspend fun ventaSincronizada(): String {
        val r = repo.registrarVenta(
            listOf(RepositorioLocal.ItemVenta(p1, 3), RepositorioLocal.ItemVenta(p2, 1)), 0,
            listOf(ReglasVenta.Pago("YAPE", 6500)),
        )
        sync.sincronizar()
        return r.ventaId
    }

    private suspend fun stock(id: String) = dao.productoProyectado(id)!!.stockProyectado

    @Test
    fun devolucionParcialAptasAntesQueDanadasConImporteDelServidor() = runBlocking<Unit> {
        val ventaId = ventaSincronizada()
        val linea = dao.detallesVenta(ventaId).first { it.productoId == p1 }
        val r = servicio.devolver(ventaId, "Cliente se arrepintió", mapOf(linea.id to Cantidades(aptas = 1, danadas = 1))) { importe ->
            listOf(ReembolsoEntrada("YAPE", importe))
        }
        assertEquals(3000L, r.importe_total_centimos) // 1500 + 1500, piso acumulado
        assertEquals(listOf(true, false), r.detalles.map { it.reingresa_stock })
        assertEquals("DEVUELTA_PARCIAL", r.estado_venta)
        sync.sincronizar()
        assertEquals(8L, stock(p1)) // 10 − 3 + 1 apta (la dañada no reingresa)
        assertEquals("DEVUELTA_PARCIAL", dao.venta(ventaId)!!.estado)
        // El límite acumulado cuenta lo ya devuelto: quedaba 1; pedir 2 se rechaza antes de llamar al servidor.
        val e = assertThrows(OperacionRechazada::class.java) {
            runBlocking { servicio.devolver(ventaId, "otra", mapOf(linea.id to Cantidades(aptas = 2))) { listOf(ReembolsoEntrada("YAPE", it)) } }
        }
        assertEquals("CANTIDAD_EXCEDIDA", e.codigo)
        // La última unidad recoge el resto del piso.
        val ultima = servicio.devolver(ventaId, "resto", mapOf(linea.id to Cantidades(aptas = 1))) { listOf(ReembolsoEntrada("YAPE", it)) }
        assertEquals(1500L, ultima.importe_total_centimos)
    }

    @Test
    fun reintentoTrasRespuestaPerdidaReconoceLaDevolucionYUnSoloEfecto() = runBlocking<Unit> {
        val ventaId = ventaSincronizada()
        val linea = dao.detallesVenta(ventaId).first { it.productoId == p1 }
        servidor.perderRespuestaDevolucion = 1
        val pedir = suspend {
            servicio.devolver(ventaId, "defecto", mapOf(linea.id to Cantidades(aptas = 2))) { listOf(ReembolsoEntrada("EFECTIVO", it)) }
        }
        val error = assertThrows(ApiError::class.java) { runBlocking { pedir() } }
        assertTrue(error.esRed) // resultado incierto
        val r = pedir()
        // El servidor ya la tenía (la respuesta se perdió): se reconoce por su ID derivado y no se reenvía.
        assertEquals(1, servidor.clavesRecibidas.size)
        assertEquals(1, servidor.devolucionesSrv.size)
        assertEquals(servidor.devolucionesSrv.single().id, r.id)
        assertEquals(3000L, r.importe_total_centimos)
        // Un contenido distinto usa otra clave (no se reutiliza el ID para otro contenido).
        sync.sincronizar()
        servicio.devolver(ventaId, "defecto", mapOf(linea.id to Cantidades(aptas = 1))) { listOf(ReembolsoEntrada("EFECTIVO", it)) }
        assertTrue(servidor.clavesRecibidas.last() != servidor.clavesRecibidas[0])
    }

    @Test
    fun anularExigeVentaConfirmadaYPideDanadasYMotivo() = runBlocking<Unit> {
        val ventaId = ventaSincronizada()
        val l1 = dao.detallesVenta(ventaId).first { it.productoId == p1 }
        val sinMotivo = assertThrows(OperacionRechazada::class.java) { runBlocking { servicio.anular(ventaId, "  ") } }
        assertEquals("MOTIVO_REQUERIDO", sinMotivo.codigo)
        val e = assertThrows(OperacionRechazada::class.java) { runBlocking { servicio.anular(ventaId, "error", mapOf(l1.id to 9L)) } }
        assertEquals("CANTIDAD_INVALIDA", e.codigo)
        val r = servicio.anular(ventaId, "Venta duplicada", mapOf(l1.id to 1L))
        assertEquals(6500L, r.importe_total_centimos)
        // aptas antes que dañadas, nunca reingresa_stock fijo en true
        assertEquals(listOf(true, false, true), r.detalles.map { it.reingresa_stock })
        assertEquals(listOf(YAPE_6500), r.reembolsos.map { it.metodo to it.importe_centimos })
        sync.sincronizar()
        assertEquals("ANULADA", dao.venta(ventaId)!!.estado)
        assertEquals(9L, stock(p1)) // 10 − 3 + 2 aptas
        assertEquals(10L, stock(p2))
        val otra = assertThrows(OperacionRechazada::class.java) { runBlocking { servicio.anular(ventaId, "otra vez") } }
        assertTrue(otra.codigo == "VENTA_CERRADA")
    }

    @Test
    fun noSeAnulaUnaVentaConDevolucionesParciales() = runBlocking<Unit> {
        val ventaId = ventaSincronizada()
        val l2 = dao.detallesVenta(ventaId).first { it.productoId == p2 }
        servicio.devolver(ventaId, "parcial", mapOf(l2.id to Cantidades(aptas = 1))) { listOf(ReembolsoEntrada("YAPE", it)) }
        sync.sincronizar()
        val e = assertThrows(OperacionRechazada::class.java) { runBlocking { servicio.anular(ventaId, "x") } }
        assertEquals("VENTA_NO_ANULABLE", e.codigo)
    }

    @Test
    fun exigeAutoridadYVentaSincronizada() = runBlocking<Unit> {
        // Venta local aún sin sincronizar.
        val r = repo.registrarVenta(listOf(RepositorioLocal.ItemVenta(p1, 1)), 0, listOf(ReglasVenta.Pago("YAPE", 1500)))
        val local = assertThrows(OperacionRechazada::class.java) { runBlocking { servicio.preparar(r.ventaId) } }
        assertEquals("VENTA_SIN_SINCRONIZAR", local.codigo)
        sync.sincronizar()
        val e = dao.estado()!!
        dao.guardarEstado(e.conControl(e.control().copy(estado = EstadoLocal.SIN_PERMISO)))
        val sin = assertThrows(OperacionRechazada::class.java) { runBlocking { servicio.preparar(r.ventaId) } }
        assertEquals("SIN_AUTORIDAD", sin.codigo)
    }

    @Test
    fun calculoPuroCoincideConLaFormulaDelServidor() {
        val lineas = listOf(Devoluciones.LineaDevolvible("a", 3, 2000))
        val c = Devoluciones.calcular(lineas, emptyMap(), mapOf("a" to Cantidades(aptas = 1, danadas = 2)))
        assertEquals(2000L, c.importeCentimos)
        assertEquals(listOf(true, false), c.detalles.map { it.reingresa_stock })
        assertThrows(Devoluciones.DevolucionInvalida::class.java) { Devoluciones.validarReembolsos(10, listOf(ReembolsoEntrada("YAPE", 5))) }
        assertThrows(Devoluciones.DevolucionInvalida::class.java) {
            Devoluciones.validarReembolsos(10, listOf(ReembolsoEntrada("YAPE", 5), ReembolsoEntrada("YAPE", 5)))
        }
    }

    private companion object {
        val YAPE_6500 = "YAPE" to 6500L
    }
}
