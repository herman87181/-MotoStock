package com.motostock.mobile.dominio

import com.motostock.mobile.Contratos
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Equivalencia Kotlin ↔ Python con los vectores generados desde el backend. */
class VectoresCompartidosTest {
    private val vectores = Contratos.leer("vectores_compartidos.json")

    @Test
    fun repartoDescuentoCoincideConPython() {
        val casos = vectores.getValue("reparto_descuento").jsonArray
        assertTrue(casos.isNotEmpty())
        casos.forEach { c ->
            val o = c.jsonObject
            val subtotales = o.getValue("subtotales").jsonArray.map { it.jsonPrimitive.long }
            val claves = o.getValue("claves").jsonArray.map { it.jsonPrimitive.content }
            val esperado = o.getValue("esperado").jsonArray.map { it.jsonPrimitive.long }
            val obtenido = Dinero.repartirDescuento(subtotales, o.getValue("descuento").jsonPrimitive.long, claves)
            assertEquals("caso $o", esperado, obtenido)
            assertEquals(o.getValue("descuento").jsonPrimitive.long, obtenido.sum())
        }
    }

    @Test
    fun importeDevolucionAcumuladoCoincideConPython() {
        val casos = vectores.getValue("importe_devolucion").jsonArray
        assertTrue(casos.isNotEmpty())
        casos.forEach { c ->
            val o = c.jsonObject
            val total = o.getValue("total_linea").jsonPrimitive.long
            val vendida = o.getValue("cantidad_vendida").jsonPrimitive.long
            var devueltas = 0L
            var importe = 0L
            o.getValue("pasos").jsonArray.forEach { p ->
                val paso = p.jsonObject
                val cantidad = paso.getValue("cantidad").jsonPrimitive.long
                val obtenido = Dinero.importeDevolucion(total, vendida, devueltas, importe, cantidad)
                assertEquals("caso $o paso $paso", paso.getValue("importe").jsonPrimitive.long, obtenido)
                devueltas += cantidad
                importe += obtenido
            }
            if (devueltas == vendida) assertEquals(total, importe)
        }
    }

    @Test
    fun validacionDeCodigosCoincideConPython() {
        val casos = vectores.getValue("validacion_codigos").jsonArray
        assertTrue(casos.isNotEmpty())
        casos.forEach { c ->
            val o = c.jsonObject
            val valido = Codigos.validar(o.getValue("codigo").jsonPrimitive.content, o.getValue("formato").jsonPrimitive.content) == null
            assertEquals("caso $o", o.getValue("valido").jsonPrimitive.boolean, valido)
        }
    }

    @Test
    fun equivalenciasDeCodigoCoincidenConPython() {
        val casos = vectores.getValue("equivalencias_codigo").jsonArray
        assertTrue(casos.isNotEmpty())
        casos.forEach { c ->
            val o = c.jsonObject
            val esperado = o.getValue("variantes").jsonArray.map { it.jsonPrimitive.content }
            assertEquals("caso $o", esperado, Codigos.variantesEquivalentes(o.getValue("codigo").jsonPrimitive.content))
        }
    }

    @Test
    fun idDeAjusteDeConteoCoincideConPython() {
        val ajuste = vectores.getValue("ajuste_conteo").jsonObject
        assertEquals(
            IdsDeterministas.NAMESPACE_AJUSTE_CONTEO.toString(),
            ajuste.getValue("namespace").jsonPrimitive.content,
        )
        val casos = ajuste.getValue("casos").jsonArray
        assertTrue(casos.isNotEmpty())
        casos.forEach { c ->
            val o = c.jsonObject
            assertEquals(
                o.getValue("operacion_ajuste_id").jsonPrimitive.content,
                IdsDeterministas.ajusteDeConteo(o.getValue("conteo_id").jsonPrimitive.content),
            )
        }
    }
}
