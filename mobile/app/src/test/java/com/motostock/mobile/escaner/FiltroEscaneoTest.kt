package com.motostock.mobile.escaner

import org.junit.Assert.assertEquals
import org.junit.Test

class FiltroEscaneoTest {
    @Test
    fun emiteAlEntrarYNoRepiteMientrasSigueVisible() {
        val f = FiltroEscaneo(cuadrosAusencia = 2)
        assertEquals(listOf("A"), f.procesar(setOf("A")))
        repeat(50) { assertEquals(emptyList<String>(), f.procesar(setOf("A"))) }
    }

    @Test
    fun parpadeoCortoNoReemiteYReingresoSi() {
        val f = FiltroEscaneo(cuadrosAusencia = 2)
        f.procesar(setOf("A"))
        assertEquals(emptyList<String>(), f.procesar(emptySet())) // 1 cuadro ausente
        assertEquals(emptyList<String>(), f.procesar(setOf("A"))) // parpadeo: sigue "presente"
        f.procesar(emptySet()); f.procesar(emptySet()) // desaparece de verdad
        assertEquals(listOf("A"), f.procesar(setOf("A"))) // reingreso
    }

    @Test
    fun variosCodigosIndependientes() {
        val f = FiltroEscaneo(cuadrosAusencia = 1)
        assertEquals(listOf("A"), f.procesar(setOf("A")))
        assertEquals(listOf("B"), f.procesar(setOf("A", "B")))
        assertEquals(emptyList<String>(), f.procesar(setOf("B")))
        assertEquals(listOf("A"), f.procesar(setOf("A", "B")))
    }
}
