package com.motostock.mobile.seguridad

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Estado de bloqueo de la interfaz. Solo oculta la UI: no toca la sesión, la cola ni
 * la autoridad (la sincronización en segundo plano sigue igual) y desbloquear con el
 * PIN no concede permiso de escritura (RN-80, docs/08).
 *
 * El tiempo en segundo plano se mide con un reloj monótono ([relojMonotono]) para que
 * cambiar la hora del equipo no evite el bloqueo.
 */
class BloqueoApp(
    private val pin: PinLocal,
    private val relojMonotono: () -> Long,
    private val inactividadMs: () -> Long,
) {
    private val _bloqueada = MutableStateFlow(pin.configurado) // arranque en frío con PIN: bloqueada
    val bloqueada: StateFlow<Boolean> = _bloqueada.asStateFlow()
    private var salioEn: Long? = null

    fun alSalirDePrimerPlano() {
        if (salioEn == null) salioEn = relojMonotono()
    }

    fun alVolverAPrimerPlano() {
        val salida = salioEn ?: return
        salioEn = null
        if (pin.configurado && relojMonotono() - salida >= inactividadMs()) _bloqueada.value = true
    }

    fun bloquearAhora() {
        if (pin.configurado) _bloqueada.value = true
    }

    fun desbloquear(ingresado: String): PinLocal.Resultado {
        val r = pin.verificar(ingresado)
        if (r == PinLocal.Resultado.Correcto) _bloqueada.value = false
        return r
    }

    /** Tras configurar, cambiar o quitar el PIN desde una pantalla ya desbloqueada. */
    fun alCambiarPin() {
        if (!pin.configurado) _bloqueada.value = false
    }
}
