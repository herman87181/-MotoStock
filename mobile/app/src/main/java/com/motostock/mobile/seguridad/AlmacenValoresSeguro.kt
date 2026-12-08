package com.motostock.mobile.seguridad

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Valores cifrados con AES-256-GCM y una clave no exportable de Android Keystore
 * (protege el verificador del PIN: docs/08). En disco solo hay IV + texto cifrado.
 */
class AlmacenValoresSeguro(context: Context) : AlmacenValores {
    private val prefs = context.getSharedPreferences("motostock_pin", Context.MODE_PRIVATE)

    @Synchronized
    override fun leer(clave: String): String? =
        prefs.getString(clave, null)?.let { runCatching { descifrar(it) }.getOrNull() }

    @Synchronized
    override fun guardar(valores: Map<String, String>) {
        prefs.edit(commit = true) { valores.forEach { (k, v) -> putString(k, cifrar(v)) } }
    }

    @Synchronized
    override fun borrar(claves: Collection<String>) {
        prefs.edit(commit = true) { claves.forEach { remove(it) } }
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
        val partes = guardado.split(":")
        val cipher = Cipher.getInstance(TRANSFORMACION).apply {
            init(Cipher.DECRYPT_MODE, clave(), GCMParameterSpec(128, Base64.decode(partes[0], Base64.NO_WRAP)))
        }
        return String(cipher.doFinal(Base64.decode(partes[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "motostock_pin_v1"
        const val TRANSFORMACION = "AES/GCM/NoPadding"
    }
}
