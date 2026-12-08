package com.motostock.mobile.dominio

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest

/**
 * JSON canónico equivalente a `json.dumps(sort_keys=True, separators=(",", ":"),
 * ensure_ascii=False)` de Python, para que el hash de una operación de la cola sea
 * el mismo que calcula `hash_operacion` en el backend (tipo + época + contenido; la
 * generación del servidor no forma parte del hash).
 */
object JsonCanonico {
    fun serializar(elemento: JsonElement): String = StringBuilder().also { escribir(elemento, it) }.toString()

    fun hashOperacion(tipo: String, contenido: JsonObject, versionControl: Long): String {
        val sobre = buildJsonObject {
            put("tipo", tipo)
            put("version_control", versionControl)
            put("contenido", contenido)
        }
        val bytes = MessageDigest.getInstance("SHA-256").digest(serializar(sobre).toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun escribir(e: JsonElement, sb: StringBuilder) {
        when (e) {
            is JsonNull -> sb.append("null")
            is JsonObject -> {
                sb.append('{')
                e.keys.sorted().forEachIndexed { i, k ->
                    if (i > 0) sb.append(',')
                    cadena(k, sb)
                    sb.append(':')
                    escribir(e.getValue(k), sb)
                }
                sb.append('}')
            }
            is JsonArray -> {
                sb.append('[')
                e.forEachIndexed { i, v ->
                    if (i > 0) sb.append(',')
                    escribir(v, sb)
                }
                sb.append(']')
            }
            is JsonPrimitive -> if (e.isString) cadena(e.content, sb) else sb.append(e.content)
        }
    }

    private fun cadena(s: String, sb: StringBuilder) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (c.code < 0x20) sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        sb.append('"')
    }
}
