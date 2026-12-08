package com.motostock.mobile.red

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * DTOs del contrato 1.1 (`contracts/openapi.json`). Nombres JSON en español, idénticos
 * al backend. Todo importe es `Long` en céntimos; no hay `Double`/`Float` en el contrato.
 */
object JsonContrato {
    /** Tolerante a campos nuevos del servidor (compatibilidad hacia adelante, docs/05). */
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
}

// ---------- Errores ----------
@Serializable
data class ErrorCuerpo(
    val codigo: String,
    val mensaje: String,
    val detalles: JsonObject = JsonObject(emptyMap()),
    val request_id: String? = null,
)

@Serializable
data class ErrorRespuesta(val error: ErrorCuerpo)

// ---------- Autenticación ----------
@Serializable
data class DispositivoEntrada(val id: String? = null, val tipo: String = "MOBILE", val nombre: String)

@Serializable
data class LoginEntrada(val nombre_usuario: String, val password: String, val dispositivo: DispositivoEntrada)

@Serializable
data class RefreshEntrada(val refresh_token: String)

@Serializable
data class CambioPasswordEntrada(val password_actual: String, val password_nuevo: String)

@Serializable
data class UsuarioRespuesta(val id: String, val nombre_usuario: String, val debe_cambiar_password: Boolean)

@Serializable
data class DispositivoRespuesta(
    val id: String,
    val nombre: String,
    val tipo: String,
    val activo: Boolean,
    val prefijo_codigo: String,
    val contador_producto: Long,
    val contador_venta: Long,
)

// ---------- Vinculación PC ↔ móvil (AC-26) ----------
@Serializable
data class TokenVinculacionRespuesta(
    val id_token: String,
    val token: String,
    val expiracion: String,
)

@Serializable
data class VinculacionConfirmarEntrada(val token: String)

@Serializable
data class VinculacionRespuesta(
    val id: String,
    val movil_id: String,
    val desktop_id: String,
    val fecha: String,
    val revocado_en: String? = null,
)

@Serializable
data class VinculacionOpcional(val vinculacion: VinculacionRespuesta? = null)

@Serializable
data class TransferenciaInfo(
    val transferencia_id: String,
    val origen_id: String? = null,
    val destino_id: String? = null,
    val etapa: String? = null,
    val cursor_requerido: Long? = null,
    val secuencia_liberada: Long? = null,
)

@Serializable
data class ControlRespuesta(
    val estado: String,
    val dispositivo_autorizado_id: String? = null,
    val version_control: Long,
    val generacion_servidor: String,
    val ultimo_cursor: Long,
    val transferencia: TransferenciaInfo? = null,
)

@Serializable
data class SesionRespuesta(
    val access_token: String,
    val refresh_token: String,
    val token_type: String = "bearer",
    val expiracion: String,
    val usuario: UsuarioRespuesta,
    val dispositivo: DispositivoRespuesta,
    val control: ControlRespuesta,
)

@Serializable
data class MeRespuesta(
    val usuario: UsuarioRespuesta,
    val dispositivo: DispositivoRespuesta,
    val sesion_id: String,
    val control: ControlRespuesta,
    val tiene_autoridad: Boolean,
)

// ---------- Catálogo ----------
@Serializable
data class CodigoRespuesta(
    val id: String,
    val producto_id: String,
    val codigo: String,
    val tipo: String,
    val formato: String,
    val activo: Boolean,
    val version: Long,
)

@Serializable
data class ProductoRespuesta(
    val id: String,
    val categoria_id: String,
    val codigo_interno: String,
    val nombre: String,
    val marca: String? = null,
    val numero_parte: String? = null,
    val descripcion: String? = null,
    val precio_venta_centimos: Long,
    val stock_actual: Long,
    val stock_minimo: Long? = null,
    val activo: Boolean,
    val version: Long,
    val version_stock: Long,
    val creado_en: String,
    val actualizado_en: String,
    val codigos: List<CodigoRespuesta> = emptyList(),
)

@Serializable
data class CategoriaRespuesta(
    val id: String,
    val nombre: String,
    val descripcion: String? = null,
    val activo: Boolean,
    val version: Long,
    val creado_en: String? = null,
    val actualizado_en: String? = null,
)

@Serializable
data class ConfiguracionRespuesta(
    val nombre_negocio: String,
    val moneda: String,
    val zona_horaria: String,
    val version: Long,
)

@Serializable
data class DetalleConteoRespuesta(
    val producto_id: String,
    val stock_esperado: Long,
    val cantidad_contada: Long? = null,
    val version_stock: Long,
    val observacion: String? = null,
)

@Serializable
data class ConteoRespuesta(
    val id: String,
    val tipo: String,
    val estado: String,
    val iniciado_en: String,
    val finalizado_en: String? = null,
    val operacion_ajuste_id: String? = null,
    val version: Long,
    val detalles: List<DetalleConteoRespuesta> = emptyList(),
)

@Serializable
data class DetalleVentaRespuesta(
    val id: String,
    val producto_id: String,
    val nombre_producto: String,
    val codigo_producto: String,
    val cantidad: Long,
    val precio_unitario_centimos: Long,
    val subtotal_centimos: Long,
    val descuento_asignado_centimos: Long,
    val total_centimos: Long,
)

@Serializable
data class PagoRespuesta(
    val id: String,
    val metodo: String,
    val importe_centimos: Long,
    val recibido_centimos: Long? = null,
    val vuelto_centimos: Long? = null,
)

@Serializable
data class VentaRespuesta(
    val id: String,
    val codigo_venta: String,
    val fecha: String,
    val registrado_en: String,
    val estado: String,
    val nombre_negocio: String,
    val subtotal_centimos: Long,
    val descuento_centimos: Long,
    val total_centimos: Long,
    val operacion_inventario_id: String,
    val detalles: List<DetalleVentaRespuesta> = emptyList(),
    val pagos: List<PagoRespuesta> = emptyList(),
    val sincronizacion: String? = null,
)

@Serializable
data class BusquedaCodigoRespuesta(val producto: ProductoRespuesta, val codigo: CodigoRespuesta)

// ---------- Altas que viajan en la cola (contenido de OperacionPush) ----------
@Serializable
data class CodigoEntrada(val id: String, val codigo: String, val formato: String)

@Serializable
data class ProductoAlta(
    val id: String,
    val categoria_id: String,
    val nombre: String,
    val marca: String? = null,
    val numero_parte: String? = null,
    val descripcion: String? = null,
    val precio_venta_centimos: Long,
    val stock_inicial: Long = 0,
    val stock_minimo: Long? = null,
    val codigo_interno: String? = null,
    val codigos_fabrica: List<CodigoEntrada> = emptyList(),
    val codigo_interno_barra: CodigoEntrada? = null,
)

@Serializable
data class CategoriaAlta(val id: String, val nombre: String, val descripcion: String? = null)

@Serializable
data class ProductoCantidad(val producto_id: String, val cantidad: Long)

@Serializable
data class EntradaAlta(
    val id: String,
    val proveedor: String? = null,
    val motivo: String? = null,
    val productos: List<ProductoCantidad>,
    val fecha: String? = null,
)

@Serializable
data class ConteoAlta(
    val id: String,
    val tipo: String,
    val producto_ids: List<String> = emptyList(),
    val fecha: String? = null,
)

@Serializable
data class DetalleConteoEntrada(val producto_id: String, val cantidad_contada: Long? = null, val observacion: String? = null)

/** Contenido de EDITAR_CONTEO: ConteoDetallePatch + id del conteo. */
@Serializable
data class ConteoEditar(val id: String, val version_esperada: Long, val detalles: List<DetalleConteoEntrada>)

/** Contenido de CONFIRMAR_CONTEO: ConteoConfirmar + id del conteo. */
@Serializable
data class ConteoConfirmar(
    val id: String,
    val version_esperada: Long,
    val motivo: String,
    val aceptar_no_contados: Boolean = false,
)

/** Contenido de CANCELAR_CONTEO: ConteoCancelar + id del conteo. */
@Serializable
data class ConteoCancelar(val id: String, val version_esperada: Long)

@Serializable
data class LineaVenta(
    val producto_id: String,
    val cantidad: Long,
    val precio_unitario_centimos: Long,
    val version_producto: Long,
)

@Serializable
data class PagoEntrada(val metodo: String, val importe_centimos: Long, val recibido_centimos: Long? = null)

@Serializable
data class VentaAlta(
    val id: String,
    val codigo_venta: String? = null,
    val fecha: String? = null,
    val productos: List<LineaVenta>,
    val descuento_centimos: Long = 0,
    val confirmar_total_cero: Boolean = false,
    val pagos: List<PagoEntrada> = emptyList(),
)

// ---------- Sincronización ----------
@Serializable
data class BootstrapRespuesta(
    val cursor: Long,
    val control: ControlRespuesta,
    val configuracion: ConfiguracionRespuesta,
    val categorias: List<CategoriaRespuesta> = emptyList(),
    val productos: List<ProductoRespuesta> = emptyList(),
    val ventas_ultimos_30_dias: List<VentaRespuesta> = emptyList(),
    val conteos_abiertos: List<ConteoRespuesta> = emptyList(),
)

@Serializable
data class CambioRespuesta(
    val cursor: Long,
    val entidad: String,
    val entidad_id: String,
    val tipo_cambio: String,
    val version: Long,
    val contenido: JsonObject,
)

@Serializable
data class GrupoCambios(val grupo_id: String, val cursor_final: Long, val cambios: List<CambioRespuesta>)

@Serializable
data class PullRespuesta(
    val grupos: List<GrupoCambios>,
    val siguiente_cursor: Long,
    val hay_mas: Boolean,
    val ultimo_cursor: Long,
)

@Serializable
data class OperacionPush(
    val id: String,
    val tipo: String,
    val secuencia_local: Long,
    val version_control: Long,
    val generacion_servidor: String,
    val fecha_dispositivo: String,
    val contenido: JsonObject,
)

@Serializable
data class PushEntrada(val operaciones: List<OperacionPush>)

@Serializable
data class ErrorOperacion(val codigo: String, val mensaje: String, val detalles: JsonObject = JsonObject(emptyMap()))

@Serializable
data class ResultadoOperacion(
    val id: String,
    val estado: String,
    val cursor_final: Long,
    val resultado: JsonObject? = null,
    val error: ErrorOperacion? = null,
)

@Serializable
data class PushRespuesta(val resultados: List<ResultadoOperacion>, val cursor_actual: Long)

@Serializable
data class ReciboRespuesta(
    val id: String,
    val tipo_operacion: String,
    val secuencia_local: Long? = null,
    val version_control: Long,
    val hash_contenido: String,
    val estado: String,
    val resultado: JsonObject? = null,
    val error_codigo: String? = null,
    val error_detalle: JsonObject? = null,
    val recibido_en: String,
    val procesado_en: String? = null,
    val resuelto_en: String? = null,
)

@Serializable
data class EstadoSyncRespuesta(
    val control: ControlRespuesta,
    val cursor_central: Long,
    val conflictos_conocidos: Long,
    val ultima_actividad: String? = null,
)

@Serializable
data class ConflictoItem(
    val id: String,
    val dispositivo_id: String,
    val tipo_operacion: String,
    val secuencia_local: Long? = null,
    val version_control: Long,
    val contenido: JsonObject,
    val error_codigo: String? = null,
    val error_detalle: JsonObject? = null,
    val recibido_en: String,
    val resuelto_en: String? = null,
)

@Serializable
data class ConflictosLista(val items: List<ConflictoItem>, val siguiente_cursor: String? = null)

@Serializable
data class ResolucionEntrada(
    val id_resolucion: String,
    val motivo: String,
    val accion: String,
    val datos: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class ResolucionRespuesta(
    val id: String,
    val estado: String,
    val accion: String,
    val resolucion_id: String,
    val resuelto_en: String,
    val resultado: JsonObject? = null,
)

// ---------- Control ----------
@Serializable
data class ControlActivateInicial(val version_control: Long, val generacion_servidor: String, val cursor_aplicado: Long)

@Serializable
data class ControlActivate(
    val transferencia_id: String,
    val version_control: Long,
    val generacion_servidor: String,
    val cursor_aplicado: Long,
)

@Serializable
data class ControlRelease(
    val transferencia_id: String,
    val version_control: Long,
    val generacion_servidor: String,
    val secuencia_final: Long?,
    val cursor_aplicado: Long?,
    val sin_pendientes: Boolean,
)

@Serializable
data class ControlCancel(
    val transferencia_id: String,
    val version_control: Long,
    val generacion_servidor: String,
    val motivo: String,
)

@Serializable
data class ControlRequest(
    val transferencia_id: String,
    val destino_id: String,
    val version_esperada: Long,
    val generacion_servidor: String,
)

@Serializable
data class DispositivoItem(
    val id: String,
    val nombre: String,
    val tipo: String,
    val activo: Boolean,
    val ultima_conexion: String? = null,
    val estado_conexion: String,
)

// ---------- Reportes ----------
@Serializable
data class MetodoReporte(
    val metodo: String,
    val cobrado_centimos: Long,
    val reembolsado_centimos: Long,
    val neto_centimos: Long,
)

@Serializable
data class ReporteVentasDiarias(
    val fecha: String,
    val ventas_confirmadas: Long,
    val ventas_anuladas: Long = 0,
    val unidades_vendidas: Long,
    val importe_bruto_centimos: Long,
    val descuentos_centimos: Long,
    val cobrado_centimos: Long,
    val reembolsado_centimos: Long,
    val neto_centimos: Long,
    val metodos: List<MetodoReporte> = emptyList(),
)

// ---------- Devoluciones y anulaciones (solo online: docs/05 "no emitir devolución offline") ----------
@Serializable
data class DetalleDevolucionEntrada(val detalle_venta_id: String, val cantidad: Long, val reingresa_stock: Boolean = true)

@Serializable
data class ReembolsoEntrada(val metodo: String, val importe_centimos: Long)

@Serializable
data class DevolucionAlta(
    val id: String,
    val motivo: String,
    val detalles: List<DetalleDevolucionEntrada>,
    val reembolsos: List<ReembolsoEntrada> = emptyList(),
    val fecha: String? = null,
)

@Serializable
data class AnulacionAlta(
    val id_anulacion: String,
    val motivo: String,
    val detalles: List<DetalleDevolucionEntrada>,
    val reembolsos: List<ReembolsoEntrada> = emptyList(),
    val fecha: String? = null,
)

@Serializable
data class DetalleDevolucionRespuesta(
    val detalle_venta_id: String,
    val producto_id: String,
    val cantidad: Long,
    val reingresa_stock: Boolean,
    val importe_centimos: Long,
)

@Serializable
data class ReembolsoRespuesta(val id: String, val metodo: String, val importe_centimos: Long, val fecha: String)

@Serializable
data class DevolucionRespuesta(
    val id: String,
    val venta_id: String,
    val tipo: String,
    val motivo: String,
    val importe_total_centimos: Long,
    val detalles: List<DetalleDevolucionRespuesta> = emptyList(),
    val reembolsos: List<ReembolsoRespuesta> = emptyList(),
    val operacion_inventario_id: String? = null,
    val fecha: String,
    val estado_venta: String,
)

@Serializable
data class DevolucionesLista(val items: List<DevolucionRespuesta>)

// ---------- Contenidos de operaciones offline de catálogo (sync/push) ----------
/** EDITAR_PRODUCTO: `ProductoPatch` + `id`. Solo se envían los campos que cambian. */
@Serializable
data class ProductoEditar(
    val id: String,
    val version_esperada: Long,
    val categoria_id: String? = null,
    val nombre: String? = null,
    val marca: String? = null,
    val numero_parte: String? = null,
    val descripcion: String? = null,
    val precio_venta_centimos: Long? = null,
    val stock_minimo: Long? = null,
)

/** ACTIVAR_PRODUCTO, DESACTIVAR_PRODUCTO y DESACTIVAR_CODIGO: `VersionEsperada` + `id` del recurso. */
@Serializable
data class VersionRecurso(val id: String, val version_esperada: Long)

/** ASOCIAR_CODIGO: `CodigoAlta` + `producto_id` (version_esperada es la del producto). */
@Serializable
data class CodigoAsociar(
    val producto_id: String,
    val id: String,
    val codigo: String,
    val formato: String,
    val version_esperada: Long,
)
