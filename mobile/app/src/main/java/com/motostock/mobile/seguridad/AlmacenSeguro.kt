package com.motostock.mobile.seguridad

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import com.motostock.mobile.red.AlmacenTokens
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Tokens de sesión cifrados con AES-256-GCM; la clave vive en Android Keystore y no
 * es exportable. En disco solo queda IV + texto cifrado (SharedPreferences privadas).
 * Los tokens nunca se escriben en logs.
 */
class AlmacenSeguro(context: Context) : AlmacenTokens {
    private val prefs = context.getSharedPreferences("motostock_sesion", Context.MODE_PRIVATE)

    @Volatile private var cacheAccess: String? = null
    @Volatile private var cacheRefresh: String? = null

    override fun access(): String? = cacheAccess ?: leer(CLAVE_ACCESS).also { cacheAccess = it }

    override fun refresh(): String? = cacheRefresh ?: leer(CLAVE_REFRESH).also { cacheRefresh = it }

    // commit síncrono a propósito: el refresh rotativo invalida el anterior en el servidor,
    // así que el nuevo debe quedar en disco antes de seguir.
    @Synchronized
    override fun guardar(access: String, refresh: String) {
        prefs.edit(commit = true) {
            putString(CLAVE_ACCESS, cifrar(access))
            putString(CLAVE_REFRESH, cifrar(refresh))
        }
        cacheAccess = access
        cacheRefresh = refresh
    }

    @Synchronized
    override fun borrar() {
        prefs.edit(commit = true) {
            remove(CLAVE_ACCESS)
            remove(CLAVE_REFRESH)
        }
        cacheAccess = null
        cacheRefresh = null
    }

    private fun leer(clave: String): String? {
        val guardado = prefs.getString(clave, null) ?: return null
        return runCatching { descifrar(guardado) }.getOrNull()
    }

    private fun clave(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generador = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generador.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generador.generateKey()
    }

    private fun cifrar(texto: String): String {
        val cipher = Cipher.getInstance(TRANSFORMACION).apply { init(Cipher.ENCRYPT_MODE, clave()) }
        val cifrado = cipher.doFinal(texto.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(cifrado, Base64.NO_WRAP)
    }

    private fun descifrar(guardado: String): String {
        val (iv, datos) = guardado.split(":").let { Base64.decode(it[0], Base64.NO_WRAP) to Base64.decode(it[1], Base64.NO_WRAP) }
        val cipher = Cipher.getInstance(TRANSFORMACION).apply { init(Cipher.DECRYPT_MODE, clave(), GCMParameterSpec(128, iv)) }
        return String(cipher.doFinal(datos), Charsets.UTF_8)
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "motostock_sesion_v1"
        const val TRANSFORMACION = "AES/GCM/NoPadding"
        const val CLAVE_ACCESS = "access"
        const val CLAVE_REFRESH = "refresh"
    }
}
