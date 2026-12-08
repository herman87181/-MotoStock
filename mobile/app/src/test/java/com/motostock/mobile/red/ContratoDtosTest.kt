package com.motostock.mobile.red

import com.motostock.mobile.Contratos
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Los DTOs de Kotlin frente al OpenAPI real exportado por FastAPI y los ejemplos del
 * contrato 1.1: mismos nombres de campo y los ejemplos se leen y reescriben sin perder datos.
 */
class ContratoDtosTest {
    private val esquemas = Contratos.leer("openapi.json").getValue("components").jsonObject.getValue("schemas").jsonObject
    private val ejemplos = Contratos.leer("ejemplos.json")
    private val json = JsonContrato.json

    private fun campos(esquema: String): Set<String> =
        esquemas.getValue(esquema).jsonObject["properties"]?.jsonObject?.keys ?: emptySet()

    private fun requeridos(esquema: String): Set<String> =
        esquemas.getValue(esquema).jsonObject["required"]?.jsonArray?.map { it.jsonPrimitive.content }?.toSet() ?: emptySet()

    private fun nombres(s: KSerializer<*>): Set<String> =
        (0 until s.descriptor.elementsCount).map { s.descriptor.getElementName(it) }.toSet()

    private val pares: List<Pair<KSerializer<*>, String>> = listOf(
        ErrorCuerpo.serializer() to "ErrorCuerpo",
        LoginEntrada.serializer() to "LoginEntrada",
        DispositivoEntrada.serializer() to "DispositivoEntrada",
        RefreshEntrada.serializer() to "RefreshEntrada",
        CambioPasswordEntrada.serializer() to "CambioPasswordEntrada",
        UsuarioRespuesta.serializer() to "UsuarioRespuesta",
        DispositivoRespuesta.serializer() to "DispositivoRespuesta",
        TransferenciaInfo.serializer() to "TransferenciaInfo",
        ControlRespuesta.serializer() to "ControlStatusRespuesta",
        SesionRespuesta.serializer() to "SesionRespuesta",
        MeRespuesta.serializer() to "MeRespuesta",
        CodigoRespuesta.serializer() to "CodigoRespuesta",
        ProductoRespuesta.serializer() to "ProductoRespuesta",
        CategoriaRespuesta.serializer() to "CategoriaRespuesta",
        ConfiguracionRespuesta.serializer() to "ConfiguracionRespuesta",
        DetalleConteoRespuesta.serializer() to "DetalleConteoRespuesta",
        ConteoRespuesta.serializer() to "ConteoRespuesta",
        DetalleVentaRespuesta.serializer() to "DetalleVentaRespuesta",
        PagoRespuesta.serializer() to "PagoRespuesta",
        VentaRespuesta.serializer() to "VentaRespuesta",
        BusquedaCodigoRespuesta.serializer() to "BusquedaCodigoRespuesta",
        CodigoEntrada.serializer() to "CodigoEntrada",
        ProductoAlta.serializer() to "ProductoAlta",
        CategoriaAlta.serializer() to "CategoriaAlta",
        ProductoCantidad.serializer() to "ProductoCantidad",
        EntradaAlta.serializer() to "EntradaAlta",
        ConteoAlta.serializer() to "ConteoAlta",
        DetalleConteoEntrada.serializer() to "DetalleConteoEntrada",
        LineaVenta.serializer() to "LineaVenta",
        PagoEntrada.serializer() to "PagoEntrada",
        VentaAlta.serializer() to "VentaAlta",
        BootstrapRespuesta.serializer() to "BootstrapRespuesta",
        CambioRespuesta.serializer() to "CambioRespuesta",
        GrupoCambios.serializer() to "GrupoCambios",
        PullRespuesta.serializer() to "PullRespuesta",
        OperacionPush.serializer() to "OperacionPush",
        PushEntrada.serializer() to "PushEntrada",
        ErrorOperacion.serializer() to "ErrorOperacion",
        ResultadoOperacion.serializer() to "ResultadoOperacion",
        PushRespuesta.serializer() to "PushRespuesta",
        ReciboRespuesta.serializer() to "ReciboRespuesta",
        EstadoSyncRespuesta.serializer() to "EstadoSyncRespuesta",
        ConflictoItem.serializer() to "ConflictoItem",
        ConflictosLista.serializer() to "ConflictosLista",
        ResolucionEntrada.serializer() to "ResolucionEntrada",
        ResolucionRespuesta.serializer() to "ResolucionRespuesta",
        ControlActivateInicial.serializer() to "ControlActivateInicial",
        ControlActivate.serializer() to "ControlActivate",
        ControlRelease.serializer() to "ControlRelease",
        ControlCancel.serializer() to "ControlCancel",
        ControlRequest.serializer() to "ControlRequest",
        DispositivoItem.serializer() to "DispositivoItem",
        MetodoReporte.serializer() to "MetodoReporte",
        ReporteVentasDiarias.serializer() to "ReporteVentasDiarias",
        TokenVinculacionRespuesta.serializer() to "TokenVinculacionRespuesta",
        VinculacionConfirmarEntrada.serializer() to "VinculacionConfirmar",
        VinculacionRespuesta.serializer() to "VinculacionRespuesta",
        VinculacionOpcional.serializer() to "VinculacionOpcional",
    )

    @Test
    fun camposIgualesAlOpenApi() {
        pares.forEach { (s, esquema) ->
            assertEquals("DTO ${s.descriptor.serialName} vs $esquema", campos(esquema), nombres(s))
            assertTrue("requeridos de $esquema", nombres(s).containsAll(requeridos(esquema)))
        }
    }

    @Test
    fun contenidosDeCatalogoSonElContratoMasElIdDelRecurso() {
        assertEquals(campos("ProductoPatch") + "id", nombres(ProductoEditar.serializer()))
        assertEquals(campos("VersionEsperada") + "id", nombres(VersionRecurso.serializer()))
        assertEquals(campos("CodigoAlta") + "producto_id", nombres(CodigoAsociar.serializer()))
        assertEquals(campos("DevolucionAlta"), nombres(DevolucionAlta.serializer()))
        assertEquals(campos("AnulacionAlta"), nombres(AnulacionAlta.serializer()))
        assertEquals(campos("DetalleDevolucionEntrada"), nombres(DetalleDevolucionEntrada.serializer()))
        assertEquals(campos("ReembolsoEntrada"), nombres(ReembolsoEntrada.serializer()))
        assertEquals(campos("DevolucionRespuesta"), nombres(DevolucionRespuesta.serializer()))
        assertEquals(campos("DetalleDevolucionRespuesta"), nombres(DetalleDevolucionRespuesta.serializer()))
        assertEquals(campos("ReembolsoRespuesta"), nombres(ReembolsoRespuesta.serializer()))
        assertEquals(campos("DevolucionesLista"), nombres(DevolucionesLista.serializer()))
    }

    @Test
    fun contenidosDeConteoSonPatchMasId() {
        assertEquals(campos("ConteoDetallePatch") + "id", nombres(ConteoEditar.serializer()))
        assertEquals(campos("ConteoConfirmar") + "id", nombres(ConteoConfirmar.serializer()))
        assertEquals(campos("ConteoCancelar") + "id", nombres(ConteoCancelar.serializer()))
    }

    private fun <T> idaYVuelta(clave: String, s: KSerializer<T>) {
        val original = ejemplos.getValue(clave).jsonObject
        val dto = json.decodeFromJsonElement(s, original)
        val reescrito = json.encodeToJsonElement(s, dto).jsonObject
        // Lo reescrito puede añadir valores por defecto, nunca cambiar ni perder los del ejemplo.
        original.forEach { (k, v) -> assertEquals("$clave.$k", v, reescrito[k]) }
    }

    @Test
    fun ejemplosDelContratoSeLeenYReescriben() {
        idaYVuelta("alta_producto_offline", ProductoAlta.serializer())
        idaYVuelta("venta", VentaAlta.serializer())
        idaYVuelta("push", PushEntrada.serializer())
        idaYVuelta("control_activate_inicial", ControlActivateInicial.serializer())
        idaYVuelta("control_release_movil", ControlRelease.serializer())
        idaYVuelta("control_cancel", ControlCancel.serializer())
        idaYVuelta("resolucion_vincular_recibo", ResolucionEntrada.serializer())
        idaYVuelta("resolucion_registrar_reconciliada", ResolucionEntrada.serializer())
        idaYVuelta("resolucion_declarar_no_ocurrida", ResolucionEntrada.serializer())
        idaYVuelta("error_stock", ErrorRespuesta.serializer())
        idaYVuelta("error_validacion", ErrorRespuesta.serializer())
        idaYVuelta("error_login_bloqueado", ErrorRespuesta.serializer())
    }

    @Test
    fun importesSonEnteros() {
        val venta = json.decodeFromJsonElement(VentaAlta.serializer(), ejemplos.getValue("venta"))
        assertEquals(1500L, venta.productos[0].precio_unitario_centimos)
        assertEquals(2000L, venta.pagos[0].recibido_centimos)
        // Ningún DTO declara Double/Float.
        pares.forEach { (s, _) ->
            (0 until s.descriptor.elementsCount).forEach { i ->
                val tipo = s.descriptor.getElementDescriptor(i).serialName
                assertTrue("${s.descriptor.serialName}.${s.descriptor.getElementName(i)} es $tipo", "Double" !in tipo && "Float" !in tipo)
            }
        }
    }

    @Test
    fun nulosOpcionalesNoSeEnvian() {
        val alta = CategoriaAlta("id", "Frenos")
        assertEquals(JsonObject(mapOf("id" to kotlinx.serialization.json.JsonPrimitive("id"), "nombre" to kotlinx.serialization.json.JsonPrimitive("Frenos"))), json.encodeToJsonElement(CategoriaAlta.serializer(), alta))
    }
}
