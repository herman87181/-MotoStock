package com.motostock.mobile.datos

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.motostock.mobile.dominio.ReglasVenta
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/**
 * AC-18: cerrar y abrir la app conserva la cola, el stock proyectado, la venta
 * local y sus identificadores. Usa una base Room en archivo (no en memoria).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReinicioTest {
    private val contexto = ApplicationProvider.getApplicationContext<Application>()
    private val nombreDb = "reinicio-${UUID.randomUUID()}.db"
    private val p1 = "00000000-0000-0000-0000-000000000001"

    private fun abrir(): BaseDatos = Room.databaseBuilder(contexto, BaseDatos::class.java, nombreDb).build()

    @After
    fun borrarBase() {
        contexto.deleteDatabase(nombreDb)
    }

    @Test
    fun reinicioConservaColaStockEIds() = runBlocking<Unit> {
        val servidor = ServidorFalso().apply { producto(p1, stock = 5) }

        var db = abrir()
        var sync = Sincronizador(db, servidor)
        sync.iniciarSesion("dueno", "x", "Moto")
        sync.sincronizar()
        sync.activarInicial()
        val repo = RepositorioLocal(db)
        val venta = repo.registrarVenta(
            listOf(RepositorioLocal.ItemVenta(p1, 2)),
            0,
            listOf(ReglasVenta.Pago("EFECTIVO", 3000, 3000)),
        )
        val operacionId = db.dao().noSincronizadasEnOrden().single().id
        val antes = db.dao().estado()!!
        db.close()

        // "Reinicio": base nueva sobre el mismo archivo.
        db = abrir()
        sync = Sincronizador(db, servidor)
        val dao = db.dao()

        val guardada = dao.venta(venta.ventaId)
        assertNotNull(guardada)
        assertEquals(venta.codigoVenta, guardada!!.codigoVenta)
        assertEquals(3L, dao.productoProyectado(p1)!!.stockProyectado)
        assertEquals(operacionId, dao.noSincronizadasEnOrden().single().id)
        val despues = dao.estado()!!
        assertEquals(antes.contadorVenta, despues.contadorVenta)
        assertEquals(antes.control().epoca, despues.control().epoca)
        assertEquals(antes.control().ultimaSecuencia, despues.control().ultimaSecuencia)

        // La cola reanuda tras el reinicio y confirma con el mismo ID.
        sync.sincronizar()
        assertEquals(0, dao.contarNoSincronizadas())
        assertEquals("CONFIRMADA", dao.venta(venta.ventaId)!!.estado)
        assertEquals(3L, dao.productoProyectado(p1)!!.stockProyectado)
        db.close()
    }
}
