package com.motostock.mobile.documentos

import android.app.Application
import com.motostock.mobile.datos.DetalleVentaEntidad
import com.motostock.mobile.datos.PagoVentaEntidad
import com.motostock.mobile.datos.VentaEntidad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DocumentosTest {
    private val venta = VentaEntidad("v1", "V-A001-000007", "2026-12-08T15:30:00Z", "CONFIRMADA", 5000, 500, 4500, "Repuestos Demo", origenLocal = true)
    private val detalles = listOf(
        DetalleVentaEntidad("d1", "v1", "p1", "Bujía NGK", "MS-A001-000001", 2, 1500, 3000, 300, 2700),
        DetalleVentaEntidad("d2", "v1", "p2", "Cadena 428", "MS-A001-000002", 1, 2000, 2000, 200, 1800),
    )
    private val pagos = listOf(PagoVentaEntidad("g1", "v1", "EFECTIVO", 4500, 5000, 500))

    @Test
    fun comprobanteConMontosEnCentimosYAvisoNoTributario() {
        val filas = Comprobante.filas(venta, detalles, pagos, pendienteSincronizar = true)
        val texto = filas.joinToString("\n") { it.texto + " " + (it.importe ?: "") }
        assertTrue(texto.contains("Repuestos Demo"))
        assertTrue(texto.contains("V-A001-000007"))
        assertTrue(texto.contains("08/12/2026 10:30")) // hora de Lima
        assertEquals("S/ 30.00", filas.first { it.texto == "Bujía NGK" }.importe)
        assertTrue(texto.contains("2 × S/ 15.00"))
        assertEquals("-S/ 5.00", filas.first { it.texto == "Descuento" }.importe)
        assertEquals("S/ 45.00", filas.first { it.texto == "TOTAL" }.importe)
        assertEquals("S/ 45.00", filas.first { it.texto == "Pago EFECTIVO" }.importe)
        assertEquals("S/ 5.00", filas.first { it.texto.trim() == "Vuelto" }.importe)
        assertTrue(texto.contains("Pendiente de sincronización"))
        assertEquals(AVISO_NO_TRIBUTARIO, filas.last().texto)
        assertEquals("Comprobante interno — no es comprobante tributario", AVISO_NO_TRIBUTARIO)
        assertFalse(Comprobante.filas(venta, detalles, pagos, false).any { it.texto.contains("Pendiente") })
    }

    @Test
    fun paginaEtiquetasPorHojaYValidaCantidades() {
        val a = ItemEtiqueta("Bujía", "NGK", "7501031311309", "EAN_13", 1500, 20)
        val b = ItemEtiqueta("Cadena", null, "MS-A001-000002", "CODE_128", 2000, 10)
        val hojas = Etiquetas.paginar(listOf(a, b))
        assertEquals(listOf(24, 6), hojas.map { it.size })
        assertThrows(IllegalArgumentException::class.java) { Etiquetas.paginar(listOf(a.copy(cantidad = 0))) }
        assertThrows(IllegalArgumentException::class.java) { Etiquetas.paginar(listOf(a.copy(cantidad = 501))) }
        assertEquals("S/ 15.00", Etiquetas.textoPrecio(1500))
    }

    @Test
    fun barrasValidasConZonaDeSilencioYInvalidasSinBarra() {
        val ean = Etiquetas.modulos("7501031311309", "EAN_13")!!
        assertEquals(95 + 22, ean.size) // 95 módulos + 11 de silencio a cada lado
        assertTrue((0 until 11).none { ean[it] } && (ean.size - 11 until ean.size).none { ean[it] })
        assertTrue(ean[11]) // empieza con la barra de guarda
        assertFalse(ean.first()); assertFalse(ean.last())
        assertTrue(ean.any { it })
        assertNotNull(Etiquetas.modulos("MS-A001-000002", "CODE_128"))
        assertNull(Etiquetas.modulos("7501031311300", "EAN_13")) // dígito de control incorrecto
        assertNull(Etiquetas.modulos("123", "FORMATO_RARO"))
    }
}
