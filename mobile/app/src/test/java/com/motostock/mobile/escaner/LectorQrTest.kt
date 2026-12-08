package com.motostock.mobile.escaner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** El QR de vinculación solo aporta el token; se valida localmente su forma. */
class LectorQrTest {
    private val valido = "A".repeat(64)

    @Test
    fun aceptaTokensConLaFormaDelBackend() {
        assertEquals(valido, tokenVinculacionDesdeQr(valido))
        assertEquals(valido, tokenVinculacionDesdeQr("\n  $valido  \r\n"))
    }

    @Test
    fun rechazaValoresVaciosOCortos() {
        assertNull(tokenVinculacionDesdeQr(null))
        assertNull(tokenVinculacionDesdeQr(""))
        assertNull(tokenVinculacionDesdeQr("   "))
        assertNull(tokenVinculacionDesdeQr("corto"))
    }

    @Test
    fun rechazaEspaciosInternosYExcesoDeLongitud() {
        assertNull(tokenVinculacionDesdeQr("A".repeat(10) + " " + "B".repeat(10)))
        assertNull(tokenVinculacionDesdeQr("A".repeat(257)))
        assertEquals("A".repeat(20), tokenVinculacionDesdeQr("A".repeat(20)))
        assertEquals("A".repeat(256), tokenVinculacionDesdeQr("A".repeat(256)))
    }
}
