package com.motostock.mobile.dominio

import com.motostock.mobile.Contratos
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DineroTest {
    @Test
    fun repartoSinDesbordarConImportesMaximos() {
        // s × d supera Long.MAX_VALUE: se calcula con BigInteger.
        val r = Dinero.repartirDescuento(listOf(999_999_999_999L, 1L), 999_999_999_999L, listOf("a", "b"))
        assertEquals(999_999_999_999L, r.sum())
    }

    @Test
    fun descuentoMayorAlSubtotalSeRechaza() {
        assertThrows(Dinero.DescuentoInvalido::class.java) { Dinero.repartirDescuento(listOf(100), 101, listOf("a")) }
    }

    @Test
    fun formatoYParseoSinComaFlotante() {
        assertEquals("S/ 1,234.50", Dinero.formatear(123_450))
        assertEquals("S/ 0.05", Dinero.formatear(5))
        assertEquals(1250L, Dinero.parsear("12.5"))
        assertEquals(1250L, Dinero.parsear("12,50"))
        assertEquals(1200L, Dinero.parsear("12"))
        assertNull(Dinero.parsear("12.555"))
        assertNull(Dinero.parsear("-3"))
        assertNull(Dinero.parsear("abc"))
        assertNull(Dinero.parsear("10000000000.00"))
    }
}

class CodigosTest {
    @Test
    fun soloSeQuitanDelimitadoresDeTransporte() {
        assertEquals("ABC", Codigos.limpiarTransporte("\r\nABC\t"))
        assertEquals(" ABC", Codigos.limpiarTransporte(" ABC\n"))
        assertNotNull(Codigos.validar(" ABC", "CODE_128"))
        assertNotNull(Codigos.validar("AB\u0001C", "CODE_128"))
        assertNotNull(Codigos.validar("ÑANDÚ", "CODE_128"))
        assertNull(Codigos.validar("0001234", "CODE_128"))
    }

    @Test
    fun codigosInternosConPrefijo() {
        assertEquals("MS-A001-000001", Codigos.codigoInternoProducto("A001", 1))
        assertEquals("V-A001-000042", Codigos.codigoVenta("A001", 42))
        assertNull(Codigos.validar(Codigos.codigoInternoProducto("A001", 1), "CODE_128"))
    }
}

class JsonCanonicoTest {
    @Test
    fun hashDelEjemploDePushCoincideConPython() {
        val op = Contratos.leer("ejemplos.json").getValue("push").jsonObject.getValue("operaciones").jsonArray[0].jsonObject
        val hash = JsonCanonico.hashOperacion(
            op.getValue("tipo").jsonPrimitive.content,
            op.getValue("contenido").jsonObject,
            op.getValue("version_control").jsonPrimitive.long,
        )
        // Calculado con backend/app/core/operaciones.py::hash_operacion (mismo algoritmo).
        assertEquals("8cbdfdf7ddfb34940d208d7c031e52e74a8fe01602749d88861c8cc3c0debcdf", hash)
    }

    @Test
    fun escapesIgualesAJsonDumpsDePython() {
        val c = Json.parseToJsonElement("""{"nombre":"Bujía \"NGK\"\n\tñ","z":[1,null,true],"a":{"b":"\u0001x\u007f"}}""").jsonObject
        assertEquals("{\"a\":{\"b\":\"\\u0001x\u007f\"},\"nombre\":\"Bujía \\\"NGK\\\"\\n\\tñ\",\"z\":[1,null,true]}", JsonCanonico.serializar(c))
        assertEquals("1c558f8b789d5a269b369abbb81a2ea657c6a669e4116a29bab8119ff791e147", JsonCanonico.hashOperacion("CREAR_CATEGORIA", c, 7))
    }
}

class ReglasVentaTest {
    private fun linea(id: String, cant: Long, precio: Long, stock: Long = 100) = ReglasVenta.Linea(id, cant, precio, stock)

    @Test
    fun ventaDelEjemploDelContrato() {
        val c = ReglasVenta.calcular(
            listOf(linea("e89e47c7-45d1-42b6-a3ce-bcf994889eb6", 2, 1500)),
            200,
            listOf(ReglasVenta.Pago("EFECTIVO", 1000, 2000), ReglasVenta.Pago("YAPE", 1800)),
            false,
        )
        assertEquals(3000L, c.subtotal)
        assertEquals(2800L, c.total)
        assertEquals(listOf(200L), c.descuentosPorLinea)
        assertEquals(1000L, c.vuelto)
    }

    private fun rechazo(codigo: String, bloque: () -> Unit) {
        val e = assertThrows(ReglasVenta.VentaInvalida::class.java) { bloque() }
        assertEquals(codigo, e.codigo)
    }

    @Test
    fun reglasDeServidorReplicadas() {
        rechazo("STOCK_INSUFICIENTE") { ReglasVenta.calcular(listOf(linea("a", 5, 100, stock = 3)), 0, listOf(ReglasVenta.Pago("YAPE", 500)), false) }
        rechazo("PAGOS_NO_CUADRAN") { ReglasVenta.calcular(listOf(linea("a", 1, 100)), 0, listOf(ReglasVenta.Pago("YAPE", 90)), false) }
        rechazo("PAGO_DUPLICADO") { ReglasVenta.calcular(listOf(linea("a", 1, 100)), 0, listOf(ReglasVenta.Pago("YAPE", 50), ReglasVenta.Pago("YAPE", 50)), false) }
        rechazo("EFECTIVO_INSUFICIENTE") { ReglasVenta.calcular(listOf(linea("a", 1, 100)), 0, listOf(ReglasVenta.Pago("EFECTIVO", 100, 50)), false) }
        rechazo("PAGO_INVALIDO") { ReglasVenta.calcular(listOf(linea("a", 1, 100)), 0, listOf(ReglasVenta.Pago("PLIN", 100, 100)), false) }
        rechazo("DESCUENTO_INVALIDO") { ReglasVenta.calcular(listOf(linea("a", 1, 100)), 101, emptyList(), false) }
        rechazo("CONFIRMAR_TOTAL_CERO") { ReglasVenta.calcular(listOf(linea("a", 1, 100)), 100, emptyList(), false) }
        rechazo("PRODUCTO_DUPLICADO") { ReglasVenta.calcular(listOf(linea("a", 1, 100), linea("a", 1, 100)), 0, listOf(ReglasVenta.Pago("YAPE", 200)), false) }
        val cero = ReglasVenta.calcular(listOf(linea("a", 1, 100)), 100, emptyList(), true)
        assertEquals(0L, cero.total)
    }

    @Test
    fun desbordamientoSeConvierteEnVentaInvalida() {
        val e = org.junit.Assert.assertThrows(ReglasVenta.VentaInvalida::class.java) {
            ReglasVenta.calcular(listOf(ReglasVenta.Linea("p", Long.MAX_VALUE, 2, Long.MAX_VALUE)), 0, emptyList(), false)
        }
        assertEquals("IMPORTE_FUERA_DE_RANGO", e.codigo)
    }
}
