package com.motostock.mobile.red

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Los errores de vinculación se explican en español, sin códigos técnicos en la UI. */
class MensajesVinculacionTest {
    private fun error(codigo: String, mensaje: String = "mensaje del servidor") =
        ApiError(estadoHttp = 409, codigo = codigo, mensaje = mensaje)

    @Test
    fun codigoVencidoExplicaQueHayQueGenerarOtro() {
        val texto = mensajeVinculacion(error("TOKEN_VINCULACION_INVALIDO"))
        assertTrue(texto, texto.contains("venció"))
        assertTrue(texto, texto.contains("PC"))
    }

    @Test
    fun vinculacionExistenteExplicaRevocarPrimero() {
        assertTrue(mensajeVinculacion(error("VINCULACION_EXISTENTE")).contains("Revoca"))
    }

    @Test
    fun sinConexionNoSugiereQueLaVinculacionOcurrio() {
        val texto = mensajeVinculacion(error("SIN_CONEXION"))
        assertTrue(texto, texto.contains("Sin conexión"))
        assertTrue(texto, texto.contains("inténtalo de nuevo"))
    }

    @Test
    fun demasErroresConservanElMensajeDelServidor() {
        assertEquals("mensaje del servidor", mensajeVinculacion(error("OTRO")))
    }
}
