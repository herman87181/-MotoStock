package com.motostock.mobile

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File

/** Acceso de las pruebas a `contracts/` del repositorio (ruta pasada por Gradle). */
object Contratos {
    val dir: File by lazy {
        val propiedad = System.getProperty("motostock.contracts")
        val candidatos = listOfNotNull(propiedad, "../../contracts", "../contracts").map(::File)
        candidatos.firstOrNull { File(it, "vectores_compartidos.json").isFile }
            ?: error("No se encontró contracts/ (propiedad motostock.contracts=$propiedad)")
    }

    fun leer(nombre: String): JsonObject = Json.parseToJsonElement(File(dir, nombre).readText()).jsonObject
}
