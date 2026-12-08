package com.motostock.mobile.dominio

/** Estados locales de autoridad (docs/07). Solo ACTIVO permite mutaciones offline. */
enum class EstadoLocal { SIN_PERMISO, ACTIVO, CONGELADO, LIBERADO, ACTIVACION_PENDIENTE }

/** Vista mínima del control central necesaria para reconciliar (ControlStatusRespuesta). */
data class ControlCentral(
    val estado: String,
    val dispositivoAutorizadoId: String?,
    val versionControl: Long,
    val generacionServidor: String,
    val ultimoCursor: Long,
    val transferenciaId: String? = null,
    val etapa: String? = null,
    val origenId: String? = null,
    val destinoId: String? = null,
    val cursorRequerido: Long? = null,
)

/**
 * Estado durable de autoridad del móvil. `epoca` es la `version_control` con la que
 * se firman las operaciones de la cola; `ultimaSecuencia` la última secuencia local
 * consumida en esa época (la siguiente es +1, desde 1).
 *
 * Las transiciones son funciones puras para poder probarlas sin Android; el
 * repositorio las persiste en Room dentro de la misma transacción que la operación.
 */
data class ControlLocal(
    val estado: EstadoLocal = EstadoLocal.SIN_PERMISO,
    val epoca: Long = 0,
    val generacion: String? = null,
    val transferenciaId: String? = null,
    val ultimaSecuencia: Long = 0,
    val motivo: String? = null,
) {
    val puedeEscribir: Boolean get() = estado == EstadoLocal.ACTIVO && generacion != null

    fun consumirSecuencia(): ControlLocal {
        check(puedeEscribir) { "Sin autoridad local para registrar operaciones." }
        return copy(ultimaSecuencia = ultimaSecuencia + 1)
    }

    /** Antes de llamar a activate / activate-inicial: se persiste primero. */
    fun prepararActivacion(transferencia: String?, versionEsperada: Long, generacionServidor: String): ControlLocal {
        check(estado == EstadoLocal.SIN_PERMISO || estado == EstadoLocal.LIBERADO || estado == EstadoLocal.ACTIVACION_PENDIENTE) {
            "Solo se activa sin autoridad vigente."
        }
        return copy(
            estado = EstadoLocal.ACTIVACION_PENDIENTE,
            transferenciaId = transferencia,
            epoca = versionEsperada,
            generacion = generacionServidor,
            motivo = null,
        )
    }

    /** El servidor confirmó la activación: nueva época, secuencia desde 1. */
    fun activacionConfirmada(control: ControlCentral): ControlLocal = ControlLocal(
        estado = EstadoLocal.ACTIVO,
        epoca = control.versionControl,
        generacion = control.generacionServidor,
        transferenciaId = null,
        ultimaSecuencia = 0,
    )

    /** Móvil→PC paso 2: congelar de forma durable toda nueva mutación local. */
    fun congelar(transferencia: String): ControlLocal {
        check(estado == EstadoLocal.ACTIVO || estado == EstadoLocal.CONGELADO) { "Solo se congela con autoridad activa." }
        return copy(estado = EstadoLocal.CONGELADO, transferenciaId = transferencia)
    }

    /** Móvil→PC paso 3: se marca LIBERADO antes de enviar release; nunca se revierte solo. */
    fun liberar(): ControlLocal {
        check(estado == EstadoLocal.CONGELADO || estado == EstadoLocal.LIBERADO) { "Solo se libera tras congelar." }
        return copy(estado = EstadoLocal.LIBERADO)
    }

    /**
     * Reconciliación con el estado central consultado por REST. Nunca reactiva un
     * permiso por timeout ni por ausencia de respuesta: solo con evidencia del servidor.
     */
    fun reconciliar(central: ControlCentral, yo: String): ControlLocal {
        val otraGeneracion = generacion != null && generacion != central.generacionServidor
        return when (estado) {
            EstadoLocal.ACTIVO -> when {
                otraGeneracion -> copy(estado = EstadoLocal.SIN_PERMISO, motivo = "GENERACION_OBSOLETA")
                central.estado == "TRANSFERRING" && central.origenId == yo && central.etapa == "DRENANDO_MOVIL" &&
                    central.transferenciaId != null -> congelar(central.transferenciaId)
                central.estado == "MOBILE_ACTIVE" && central.dispositivoAutorizadoId == yo -> this
                central.estado == "TRANSFERRING" && central.origenId == yo -> this
                // El servidor (respuesta real, nunca un timeout) dice que nadie tiene la autoridad:
                // fue reasignada de forma explícita. Se pierde el permiso, la cola se conserva.
                central.estado == "UNASSIGNED" -> copy(estado = EstadoLocal.SIN_PERMISO, motivo = "SIN_AUTORIDAD")
                // Otra fuente tiene autoridad confirmada por el servidor (revocación explícita).
                else -> copy(estado = EstadoLocal.SIN_PERMISO, motivo = "SIN_AUTORIDAD")
            }
            EstadoLocal.CONGELADO -> when {
                otraGeneracion -> copy(estado = EstadoLocal.SIN_PERMISO, motivo = "GENERACION_OBSOLETA")
                // Respuesta perdida de nuestra propia cancelación.
                central.etapa == "CANCELADA" && central.transferenciaId == transferenciaId &&
                    central.dispositivoAutorizadoId == yo -> activacionConfirmada(central)
                else -> this
            }
            EstadoLocal.LIBERADO -> when {
                central.estado != "TRANSFERRING" || central.transferenciaId != transferenciaId ->
                    copy(estado = EstadoLocal.SIN_PERMISO, transferenciaId = null, motivo = null)
                else -> this
            }
            EstadoLocal.ACTIVACION_PENDIENTE -> when {
                otraGeneracion -> copy(estado = EstadoLocal.SIN_PERMISO, motivo = "GENERACION_OBSOLETA")
                // Respuesta perdida de nuestra activación: el servidor ya la registró.
                central.estado == "MOBILE_ACTIVE" && central.dispositivoAutorizadoId == yo &&
                    central.transferenciaId == transferenciaId && central.versionControl == epoca + 1 ->
                    activacionConfirmada(central)
                // Sigue preparada: se reintenta la misma activación.
                central.estado == "TRANSFERRING" && central.transferenciaId == transferenciaId &&
                    central.destinoId == yo -> this
                central.estado == "UNASSIGNED" && transferenciaId == null -> this
                // Cancelada por el origen o asignada a otro: no hay permiso que asumir.
                else -> copy(estado = EstadoLocal.SIN_PERMISO, transferenciaId = null, motivo = "ACTIVACION_NO_CONFIRMADA")
            }
            EstadoLocal.SIN_PERMISO -> this
        }
    }
}
