package com.motostock.mobile.dominio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertasStockTest {
    private fun p(stock: Long, minimo: Long? = 3, activo: Boolean = true, id: String = "a") = StockObservado(id, "Bujía", stock, minimo, activo)

    @Test
    fun niveles() {
        assertEquals(NivelStock.AGOTADO, AlertasStock.nivel(0, 3))
        assertEquals(NivelStock.BAJO_MINIMO, AlertasStock.nivel(3, 3))
        assertEquals(NivelStock.NORMAL, AlertasStock.nivel(4, 3))
        assertEquals(NivelStock.NORMAL, AlertasStock.nivel(1, null)) // sin mínimo solo avisa el agotado
    }

    @Test
    fun avisaSoloAlCruzarYNoRepite() {
        var niv = AlertasStock.detectar(null, listOf(p(10))).niveles
        var r = AlertasStock.detectar(niv, listOf(p(3)))
        assertEquals(listOf(NivelStock.BAJO_MINIMO), r.cruces.map { it.nivel })
        niv = r.niveles
        r = AlertasStock.detectar(niv, listOf(p(2)))
        assertTrue(r.cruces.isEmpty()) // sigue bajo: no repite
        r = AlertasStock.detectar(r.niveles, listOf(p(0)))
        assertEquals(listOf(NivelStock.AGOTADO), r.cruces.map { it.nivel })
        r = AlertasStock.detectar(r.niveles, listOf(p(8))) // reposición: sin aviso
        assertTrue(r.cruces.isEmpty())
        r = AlertasStock.detectar(r.niveles, listOf(p(0))) // vuelve a cruzar
        assertEquals(1, r.cruces.size)
    }

    @Test
    fun lineaBaseYProductosNuevosOInactivosNoAvisan() {
        assertTrue(AlertasStock.detectar(null, listOf(p(0))).cruces.isEmpty())
        assertTrue(AlertasStock.detectar(emptyMap(), listOf(p(0))).cruces.isEmpty())
        val niv = AlertasStock.detectar(null, listOf(p(10, id = "a"))).niveles
        assertTrue(AlertasStock.detectar(niv, listOf(p(10, id = "a"), p(0, id = "nuevo"))).cruces.isEmpty())
        assertTrue(AlertasStock.detectar(niv, listOf(p(0, id = "a", activo = false))).cruces.isEmpty())
    }
}
