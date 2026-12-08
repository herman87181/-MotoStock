package com.motostock.mobile.dominio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F9-11: aviso cuando el stock cambió después de registrar el conteo. */
class ConteosTest {
    @Test
    fun sinStockVigenteNoAvisa() {
        assertFalse(stockCambioEnConteo(5, null))
    }

    @Test
    fun soloAvisaSiElStockActualDifiereDelEsperado() {
        assertFalse(stockCambioEnConteo(5, 5))
        assertTrue(stockCambioEnConteo(5, 4))
        assertTrue(stockCambioEnConteo(5, 6))
        assertFalse(stockCambioEnConteo(0, 0))
    }
}
