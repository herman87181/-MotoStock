package com.motostock.mobile.seguridad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AlmacenMemoria : AlmacenValores {
    val datos = mutableMapOf<String, String>()
    override fun leer(clave: String) = datos[clave]
    override fun guardar(valores: Map<String, String>) { datos.putAll(valores) }
    override fun borrar(claves: Collection<String>) { claves.forEach { datos.remove(it) } }
}

class PinLocalTest {
    private var ahora = 1_000_000L
    private val almacen = AlmacenMemoria()
    private fun pin() = PinLocal(almacen, { ahora }, iteraciones = 1_000)

    @Test
    fun noGuardaElPinEnClaroYUsaSalAleatoria() {
        val a = pin().apply { configurar("123456") }
        val sal1 = almacen.datos.getValue("pin_sal")
        val hash1 = almacen.datos.getValue("pin_hash")
        assertTrue(almacen.datos.values.none { it.contains("123456") })
        assertEquals(64, hash1.length) // SHA-256 derivado
        val otro = AlmacenMemoria()
        PinLocal(otro, { ahora }, 1_000).configurar("123456")
        assertNotEquals(sal1, otro.datos.getValue("pin_sal"))
        assertNotEquals(hash1, otro.datos.getValue("pin_hash"))
        assertTrue(a.configurado)
    }

    @Test
    fun validaFormato() {
        assertTrue(PinLocal.esFormatoValido("1234"))
        assertTrue(PinLocal.esFormatoValido("12345678"))
        assertFalse(PinLocal.esFormatoValido("123"))
        assertFalse(PinLocal.esFormatoValido("123456789"))
        assertFalse(PinLocal.esFormatoValido("12a4"))
        assertFalse(PinLocal.esFormatoValido("١٢٣٤")) // solo dígitos ASCII
        assertThrows(IllegalArgumentException::class.java) { pin().configurar("12") }
        assertFalse(pin().configurado)
    }

    @Test
    fun verificarConfigurarCambiarYQuitar() {
        val p = pin().apply { configurar("1234") }
        assertEquals(PinLocal.Resultado.Correcto, p.verificar("1234"))
        assertTrue(p.verificar("4321") is PinLocal.Resultado.Incorrecto)
        // Cambiar exige el actual.
        assertTrue(p.cambiar("0000", "5678") is PinLocal.Resultado.Incorrecto)
        assertEquals(PinLocal.Resultado.Correcto, p.verificar("1234"))
        assertEquals(PinLocal.Resultado.Correcto, p.cambiar("1234", "5678"))
        assertTrue(p.verificar("1234") is PinLocal.Resultado.Incorrecto)
        assertEquals(PinLocal.Resultado.Correcto, p.verificar("5678"))
        // Quitar exige el actual.
        assertTrue(p.quitar("1111") is PinLocal.Resultado.Incorrecto)
        assertTrue(p.configurado)
        assertEquals(PinLocal.Resultado.Correcto, p.quitar("5678"))
        assertFalse(p.configurado)
        assertNull(almacen.datos["pin_hash"])
        assertThrows(IllegalStateException::class.java) { pin().apply { configurar("1234"); configurar("9999") } }
    }

    @Test
    fun esperaCrecienteTrasVariosFallos() {
        assertEquals(listOf(0L, 0L, 30L, 60L, 120L, 240L, 480L, 900L, 900L), (1..9).map { PinLocal.esperaTrasFallos(it) })
        val p = pin().apply { configurar("1234") }
        repeat(2) { assertEquals(0L, (p.verificar("0000") as PinLocal.Resultado.Incorrecto).esperaSegundos) }
        val tercero = p.verificar("0000") as PinLocal.Resultado.Incorrecto
        assertEquals(30L, tercero.esperaSegundos)
        // Durante la espera ni siquiera el PIN correcto se acepta, y no cuenta como fallo.
        assertEquals(PinLocal.Resultado.Esperar(30), p.verificar("1234"))
        ahora += 29_000
        assertTrue(p.verificar("1234") is PinLocal.Resultado.Esperar)
        ahora += 1_001
        val cuarto = p.verificar("0000") as PinLocal.Resultado.Incorrecto
        assertEquals(60L, cuarto.esperaSegundos)
        ahora += 61_000
        assertEquals(PinLocal.Resultado.Correcto, p.verificar("1234"))
        // Un acierto reinicia el contador.
        assertEquals(0L, (p.verificar("0000") as PinLocal.Resultado.Incorrecto).esperaSegundos)
    }

    @Test
    fun laEsperaSobreviveAlReinicioDeLaApp() {
        val p = pin().apply { configurar("1234") }
        repeat(3) { p.verificar("0000") }
        val reiniciada = pin() // misma persistencia, objeto nuevo
        assertTrue(reiniciada.esperaRestanteSegundos() > 0)
        assertTrue(reiniciada.verificar("1234") is PinLocal.Resultado.Esperar)
    }

    @Test
    fun bloqueoAlVolverTrasInactividadSinTocarOtraCosa() {
        var mono = 0L
        val p = pin()
        val sinPin = BloqueoApp(p, { mono }, { 60_000 })
        assertFalse(sinPin.bloqueada.value) // sin PIN nunca se bloquea
        sinPin.bloquearAhora()
        assertFalse(sinPin.bloqueada.value)

        p.configurar("1234")
        val b = BloqueoApp(p, { mono }, { 60_000 })
        assertTrue(b.bloqueada.value) // arranque en frío con PIN
        assertTrue(b.desbloquear("0000") is PinLocal.Resultado.Incorrecto)
        assertTrue(b.bloqueada.value)
        assertEquals(PinLocal.Resultado.Correcto, b.desbloquear("1234"))
        assertFalse(b.bloqueada.value)

        b.alSalirDePrimerPlano(); mono += 30_000; b.alVolverAPrimerPlano()
        assertFalse(b.bloqueada.value) // volvió antes del tiempo
        b.alSalirDePrimerPlano(); mono += 60_000; b.alVolverAPrimerPlano()
        assertTrue(b.bloqueada.value)
        b.desbloquear("1234")
        b.bloquearAhora()
        assertTrue(b.bloqueada.value)
        b.desbloquear("1234")
        p.quitarSinVerificar(); b.alCambiarPin()
        b.alSalirDePrimerPlano(); mono += 600_000; b.alVolverAPrimerPlano()
        assertFalse(b.bloqueada.value)
    }
}
