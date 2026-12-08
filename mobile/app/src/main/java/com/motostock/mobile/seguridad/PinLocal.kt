package com.motostock.mobile.seguridad

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Almacén de valores secretos (el real los cifra con Android Keystore; las pruebas usan memoria). */
interface AlmacenValores {
    fun leer(clave: String): String?
    fun guardar(valores: Map<String, String>)
    fun borrar(claves: Collection<String>)
}

/**
 * PIN local opcional (RF-47, RN-80). Solo protege la interfaz del equipo: no sustituye
 * el login y NO otorga autoridad de escritura. Se guarda únicamente un hash PBKDF2 con
 * sal aleatoria (nunca el PIN) en un almacén cifrado, y nunca se escribe en logs.
 *
 * Intentos limitados: tras [FALLOS_SIN_ESPERA] fallos seguidos hay una espera que se
 * duplica (30 s, 60 s, 120 s…, máximo 15 min). El contador y la espera se persisten:
 * reiniciar la app no los reinicia.
 */
class PinLocal(
    private val almacen: AlmacenValores,
    private val reloj: () -> Long = { System.currentTimeMillis() },
    private val iteraciones: Int = ITERACIONES,
) {
    sealed interface Resultado {
        data object Correcto : Resultado
        data class Incorrecto(val intentosRestantesSinEspera: Int, val esperaSegundos: Long) : Resultado
        data class Esperar(val segundos: Long) : Resultado
    }

    val configurado: Boolean get() = almacen.leer(HASH) != null

    fun esperaRestanteSegundos(): Long {
        val hasta = almacen.leer(HASTA)?.toLongOrNull() ?: return 0
        val resto = hasta - reloj()
        return if (resto > 0) (resto + 999) / 1000 else 0
    }

    /** Primera configuración. Para cambiarlo hay que conocer el actual ([cambiar]). */
    fun configurar(pin: String) {
        check(!configurado) { "Ya hay un PIN; usa cambiar." }
        guardarNuevo(pin)
    }

    fun cambiar(actual: String, nuevo: String): Resultado {
        val r = verificar(actual)
        if (r == Resultado.Correcto) guardarNuevo(nuevo)
        return r
    }

    fun quitar(actual: String): Resultado {
        val r = verificar(actual)
        if (r == Resultado.Correcto) quitarSinVerificar()
        return r
    }

    /** Solo tras reautenticar con la contraseña de la cuenta ("olvidé mi PIN"). */
    fun quitarSinVerificar() = almacen.borrar(listOf(HASH, SAL, ITER, FALLOS, HASTA))

    fun verificar(pin: String): Resultado {
        val espera = esperaRestanteSegundos()
        if (espera > 0) return Resultado.Esperar(espera)
        val hash = almacen.leer(HASH) ?: return Resultado.Correcto
        val sal = decodificar(almacen.leer(SAL) ?: return Resultado.Correcto)
        val iter = almacen.leer(ITER)?.toIntOrNull() ?: iteraciones
        val calculado = derivar(pin, sal, iter)
        if (MessageDigest.isEqual(calculado, decodificar(hash))) {
            almacen.borrar(listOf(FALLOS, HASTA))
            return Resultado.Correcto
        }
        val fallos = (almacen.leer(FALLOS)?.toIntOrNull() ?: 0) + 1
        val segundos = esperaTrasFallos(fallos)
        val valores = mutableMapOf(FALLOS to fallos.toString())
        if (segundos > 0) valores[HASTA] = (reloj() + segundos * 1000).toString()
        almacen.guardar(valores)
        return Resultado.Incorrecto((FALLOS_SIN_ESPERA - fallos).coerceAtLeast(0), segundos)
    }

    private fun guardarNuevo(pin: String) {
        require(esFormatoValido(pin)) { "El PIN debe tener entre $MIN_DIGITOS y $MAX_DIGITOS dígitos." }
        val sal = ByteArray(16).also { SecureRandom().nextBytes(it) }
        almacen.guardar(
            mapOf(
                HASH to codificar(derivar(pin, sal, iteraciones)),
                SAL to codificar(sal),
                ITER to iteraciones.toString(),
                FALLOS to "0",
            ),
        )
        almacen.borrar(listOf(HASTA))
    }

    private fun derivar(pin: String, sal: ByteArray, iter: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), sal, iter, 256)).encoded

    private fun codificar(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun decodificar(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    companion object {
        const val ITERACIONES = 210_000
        const val MIN_DIGITOS = 4
        const val MAX_DIGITOS = 8
        const val FALLOS_SIN_ESPERA = 3
        private const val ESPERA_BASE_SEGUNDOS = 30L
        private const val ESPERA_MAXIMA_SEGUNDOS = 900L
        private const val HASH = "pin_hash"
        private const val SAL = "pin_sal"
        private const val ITER = "pin_iter"
        private const val FALLOS = "pin_fallos"
        private const val HASTA = "pin_bloqueado_hasta_ms"

        fun esFormatoValido(pin: String) = pin.length in MIN_DIGITOS..MAX_DIGITOS && pin.all { it in '0'..'9' }

        /** Espera creciente: 0 hasta el 3.er fallo; luego 30 s, 60 s, 120 s… con tope de 15 min. */
        fun esperaTrasFallos(fallos: Int): Long {
            if (fallos < FALLOS_SIN_ESPERA) return 0
            val duplicaciones = (fallos - FALLOS_SIN_ESPERA).coerceAtMost(10)
            return (ESPERA_BASE_SEGUNDOS shl duplicaciones).coerceAtMost(ESPERA_MAXIMA_SEGUNDOS)
        }
    }
}
