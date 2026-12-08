package com.motostock.mobile.dominio

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

/**
 * IDs que el servidor deriva de forma determinista y el cliente debe reconocer.
 *
 * El ajuste que genera confirmar un conteo tiene ID `uuid5(NAMESPACE_AJUSTE_CONTEO,
 * conteo_id)` (backend `inventory/service.py`). Calcularlo aquí permite marcar la
 * operación pendiente y retirar su efecto si el pull llega antes que el recibo,
 * sin contar el ajuste dos veces. Vectores en `contracts/vectores_compartidos.json`.
 */
object IdsDeterministas {
    val NAMESPACE_AJUSTE_CONTEO: UUID = UUID.fromString("5d0c3a5e-6f61-4c3c-9a9b-6d6f746f7374")

    /** Espacio de nombres del cliente para las claves de devoluciones y anulaciones online. */
    val NAMESPACE_DEVOLUCION: UUID = UUID.fromString("0b6f3c1e-8a52-4d0e-9c77-6d6f746f7374")

    /**
     * Clave de idempotencia e ID del recurso de una devolución/anulación. Se derivan del
     * contenido y de lo ya devuelto: reintentar lo mismo (incluso tras reiniciar la app)
     * reutiliza el mismo ID y produce un solo efecto; un contenido distinto, o el mismo
     * pedido tras una devolución ya aplicada, genera otro ID.
     */
    fun devolucion(huella: String, rol: String): String = uuid5(NAMESPACE_DEVOLUCION, "$rol|$huella").toString()

    /** UUID versión 5 (RFC 4122, SHA-1), igual que `uuid.uuid5` de Python. */
    fun uuid5(namespace: UUID, nombre: String): UUID {
        val ns = ByteBuffer.allocate(16)
            .putLong(namespace.mostSignificantBits)
            .putLong(namespace.leastSignificantBits)
            .array()
        val digest = MessageDigest.getInstance("SHA-1").run {
            update(ns)
            update(nombre.toByteArray(Charsets.UTF_8))
            digest()
        }
        digest[6] = ((digest[6].toInt() and 0x0f) or 0x50).toByte()
        digest[8] = ((digest[8].toInt() and 0x3f) or 0x80).toByte()
        val buffer = ByteBuffer.wrap(digest, 0, 16)
        return UUID(buffer.long, buffer.long)
    }

    /** ID de la operación de inventario que crea la confirmación del conteo. */
    fun ajusteDeConteo(conteoId: String): String =
        uuid5(NAMESPACE_AJUSTE_CONTEO, UUID.fromString(conteoId).toString()).toString()
}
