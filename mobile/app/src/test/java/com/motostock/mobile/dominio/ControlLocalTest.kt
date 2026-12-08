package com.motostock.mobile.dominio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlLocalTest {
    private val yo = "movil-1"
    private val gen = "9b1f3c52-7d0e-4a8e-b1a3-5f0c2e6d8a41"

    private fun central(
        estado: String, autorizado: String? = yo, version: Long = 2, generacion: String = gen,
        transferencia: String? = null, etapa: String? = null, origen: String? = null, destino: String? = null,
    ) = ControlCentral(estado, autorizado, version, generacion, 10, transferencia, etapa, origen, destino)

    private val activo = ControlLocal(EstadoLocal.ACTIVO, epoca = 1, generacion = gen, ultimaSecuencia = 3)

    @Test
    fun secuenciaMonotonaSoloConAutoridad() {
        assertEquals(4, activo.consumirSecuencia().ultimaSecuencia)
        assertThrows(IllegalStateException::class.java) { ControlLocal().consumirSecuencia() }
        assertThrows(IllegalStateException::class.java) { activo.congelar("t").consumirSecuencia() }
    }

    @Test
    fun activacionNuevaEpocaEmpiezaEnUno() {
        val pendiente = ControlLocal().prepararActivacion("t1", 5, gen)
        assertEquals(EstadoLocal.ACTIVACION_PENDIENTE, pendiente.estado)
        assertFalse(pendiente.puedeEscribir)
        val confirmado = pendiente.activacionConfirmada(central("MOBILE_ACTIVE", version = 6, transferencia = "t1", etapa = "COMPLETADA"))
        assertTrue(confirmado.puedeEscribir)
        assertEquals(6, confirmado.epoca)
        assertEquals(1, confirmado.consumirSecuencia().ultimaSecuencia)
    }

    @Test
    fun respuestaPerdidaDeActivacionSeReconciliaConEvidencia() {
        val pendiente = ControlLocal().prepararActivacion("t1", 5, gen)
        // Servidor aún preparando: sigue pendiente (no asume permiso).
        assertEquals(EstadoLocal.ACTIVACION_PENDIENTE, pendiente.reconciliar(central("TRANSFERRING", autorizado = "pc", version = 5, transferencia = "t1", etapa = "PREPARANDO_DESTINO", destino = yo), yo).estado)
        // Servidor confirma: ACTIVO con la época del servidor.
        val ok = pendiente.reconciliar(central("MOBILE_ACTIVE", version = 6, transferencia = "t1", etapa = "COMPLETADA"), yo)
        assertEquals(EstadoLocal.ACTIVO, ok.estado)
        assertEquals(6, ok.epoca)
        // Cancelada por el origen: sin permiso.
        assertEquals(EstadoLocal.SIN_PERMISO, pendiente.reconciliar(central("DESKTOP_ACTIVE", autorizado = "pc", version = 6, transferencia = "t1", etapa = "CANCELADA"), yo).estado)
    }

    @Test
    fun activoNoPierdePermisoSinEvidenciaYSeCongelaEnDrenaje() {
        assertEquals(activo, activo.reconciliar(central("MOBILE_ACTIVE", version = 1), yo))
        val congelado = activo.reconciliar(central("TRANSFERRING", version = 2, transferencia = "t9", etapa = "DRENANDO_MOVIL", origen = yo, destino = "pc"), yo)
        assertEquals(EstadoLocal.CONGELADO, congelado.estado)
        assertEquals("t9", congelado.transferenciaId)
        assertEquals(1, congelado.epoca) // las operaciones pendientes conservan su época
    }

    @Test
    fun generacionNuevaInvalidaLaAutoridad() {
        val r = activo.reconciliar(central("MOBILE_ACTIVE", version = 1, generacion = "otra"), yo)
        assertEquals(EstadoLocal.SIN_PERMISO, r.estado)
        assertEquals("GENERACION_OBSOLETA", r.motivo)
    }

    @Test
    fun liberadoNuncaSeReactivaSolo() {
        val liberado = activo.congelar("t9").liberar()
        assertFalse(liberado.puedeEscribir)
        assertEquals(EstadoLocal.LIBERADO, liberado.reconciliar(central("TRANSFERRING", version = 2, transferencia = "t9", etapa = "DRENANDO_MOVIL", origen = yo), yo).estado)
        assertEquals(EstadoLocal.SIN_PERMISO, liberado.reconciliar(central("DESKTOP_ACTIVE", autorizado = "pc", version = 3, transferencia = "t9", etapa = "COMPLETADA"), yo).estado)
        assertThrows(IllegalStateException::class.java) { activo.liberar() }
    }

    @Test
    fun cancelacionPerdidaSeReconciliaComoNuevaEpoca() {
        val congelado = activo.congelar("t9")
        val r = congelado.reconciliar(central("MOBILE_ACTIVE", version = 3, transferencia = "t9", etapa = "CANCELADA"), yo)
        assertEquals(EstadoLocal.ACTIVO, r.estado)
        assertEquals(3, r.epoca)
        assertEquals(0, r.ultimaSecuencia)
    }

    @Test
    fun servidorSinAsignarRevocaElPermisoSinPerderLaCola() {
        val activo = ControlLocal(EstadoLocal.ACTIVO, epoca = 3, generacion = "g", ultimaSecuencia = 4)
        val central = ControlCentral("UNASSIGNED", null, 4, "g", 10)
        val nuevo = activo.reconciliar(central, "yo")
        assertEquals(EstadoLocal.SIN_PERMISO, nuevo.estado)
        assertEquals(4L, nuevo.ultimaSecuencia)
        // Sin respuesta del servidor no hay reconciliación: el permiso nunca caduca por tiempo.
    }
}
