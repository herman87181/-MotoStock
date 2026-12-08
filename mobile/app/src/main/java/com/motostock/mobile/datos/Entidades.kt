package com.motostock.mobile.datos

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Esquema Room (docs/04 y docs/07). Importes en céntimos `Long` (INTEGER de SQLite).
 *
 * B (base sincronizada): tablas de catálogo, ventas, conteos con lo último confirmado
 * por el servidor (bootstrap/pull). P (pendientes): tabla `operaciones` (cola
 * inmutable) + `efectos_pendientes` (delta de stock de cada operación aún no
 * integrada en B). Stock proyectado = stock_base + Σ efectos_pendientes.
 */

@Entity(tableName = "categorias")
data class CategoriaEntidad(
    @PrimaryKey val id: String,
    val nombre: String,
    val descripcion: String?,
    val activo: Boolean,
    val version: Long,
    /** true mientras solo existe localmente (alta offline sin integrar por pull). */
    @ColumnInfo(name = "origen_local") val origenLocal: Boolean = false,
)

@Entity(tableName = "productos", indices = [Index("categoria_id"), Index("codigo_interno")])
data class ProductoEntidad(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "categoria_id") val categoriaId: String,
    @ColumnInfo(name = "codigo_interno") val codigoInterno: String,
    val nombre: String,
    val marca: String?,
    @ColumnInfo(name = "numero_parte") val numeroParte: String?,
    val descripcion: String?,
    @ColumnInfo(name = "precio_venta_centimos") val precioVentaCentimos: Long,
    @ColumnInfo(name = "stock_base") val stockBase: Long,
    @ColumnInfo(name = "stock_minimo") val stockMinimo: Long?,
    val activo: Boolean,
    val version: Long,
    @ColumnInfo(name = "version_stock") val versionStock: Long,
    @ColumnInfo(name = "origen_local") val origenLocal: Boolean = false,
)

@Entity(tableName = "codigos", indices = [Index("producto_id"), Index("codigo")])
data class CodigoEntidad(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "producto_id") val productoId: String,
    val codigo: String,
    val tipo: String,
    val formato: String,
    val activo: Boolean,
    val version: Long,
)

@Entity(tableName = "ventas", indices = [Index("fecha")])
data class VentaEntidad(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "codigo_venta") val codigoVenta: String,
    val fecha: String,
    val estado: String,
    @ColumnInfo(name = "subtotal_centimos") val subtotalCentimos: Long,
    @ColumnInfo(name = "descuento_centimos") val descuentoCentimos: Long,
    @ColumnInfo(name = "total_centimos") val totalCentimos: Long,
    @ColumnInfo(name = "nombre_negocio") val nombreNegocio: String,
    @ColumnInfo(name = "origen_local") val origenLocal: Boolean = false,
    /** Operación de la cola que la registró (solo ventas offline). */
    @ColumnInfo(name = "operacion_id") val operacionId: String? = null,
)

@Entity(tableName = "detalles_venta", indices = [Index("venta_id")])
data class DetalleVentaEntidad(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "venta_id") val ventaId: String,
    @ColumnInfo(name = "producto_id") val productoId: String,
    @ColumnInfo(name = "nombre_producto") val nombreProducto: String,
    @ColumnInfo(name = "codigo_producto") val codigoProducto: String,
    val cantidad: Long,
    @ColumnInfo(name = "precio_unitario_centimos") val precioUnitarioCentimos: Long,
    @ColumnInfo(name = "subtotal_centimos") val subtotalCentimos: Long,
    @ColumnInfo(name = "descuento_asignado_centimos") val descuentoAsignadoCentimos: Long,
    @ColumnInfo(name = "total_centimos") val totalCentimos: Long,
)

@Entity(tableName = "pagos_venta", indices = [Index("venta_id")])
data class PagoVentaEntidad(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "venta_id") val ventaId: String,
    val metodo: String,
    @ColumnInfo(name = "importe_centimos") val importeCentimos: Long,
    @ColumnInfo(name = "recibido_centimos") val recibidoCentimos: Long?,
    @ColumnInfo(name = "vuelto_centimos") val vueltoCentimos: Long?,
)

@Entity(tableName = "conteos")
data class ConteoEntidad(
    @PrimaryKey val id: String,
    val tipo: String,
    val estado: String,
    @ColumnInfo(name = "iniciado_en") val iniciadoEn: String,
    val version: Long,
    @ColumnInfo(name = "origen_local") val origenLocal: Boolean = false,
)

@Entity(tableName = "detalles_conteo", primaryKeys = ["conteo_id", "producto_id"])
data class DetalleConteoEntidad(
    @ColumnInfo(name = "conteo_id") val conteoId: String,
    @ColumnInfo(name = "producto_id") val productoId: String,
    @ColumnInfo(name = "stock_esperado") val stockEsperado: Long,
    @ColumnInfo(name = "cantidad_contada") val cantidadContada: Long?,
    @ColumnInfo(name = "version_stock") val versionStock: Long,
    val observacion: String?,
)

/** Estados de una operación de la cola (docs/07). */
object EstadoOperacion {
    const val PENDIENTE = "PENDIENTE"
    const val ENVIANDO = "ENVIANDO"
    const val ACK_RECIBIDO = "ACK_RECIBIDO"
    const val SINCRONIZADA = "SINCRONIZADA"
    const val ERROR = "ERROR"
    const val CONFLICTO = "CONFLICTO"

    /**
     * El propietario declaró que la operación no ocurrió (ADR-0003 C). Sin efecto: se
     * retiró su efecto pendiente, pero el registro se conserva y nunca se borra.
     */
    const val NO_OCURRIDA = "NO_OCURRIDA"
}

/** Código de error local de una operación creada en una época que ya no es la vigente. */
const val ERROR_EPOCA_ANTERIOR = "EPOCA_ANTERIOR"

/** Código informativo: la operación se volvió a sellar con la época vigente. */
const val INFO_RESELLADA = "RESELLADA"

/**
 * Sobre inmutable de la cola. `contenido` es el JSON canónico enviado tal cual en
 * cada reintento (mismo ID, mismo hash). Nunca se borra: al sincronizar solo cambia
 * de estado. (época, secuencia) es único y define el orden de envío.
 */
@Entity(
    tableName = "operaciones",
    indices = [Index(value = ["epoca", "secuencia_local"], unique = true), Index("estado")],
)
data class OperacionEntidad(
    @PrimaryKey val id: String,
    val tipo: String,
    val epoca: Long,
    @ColumnInfo(name = "secuencia_local") val secuenciaLocal: Long,
    val generacion: String,
    @ColumnInfo(name = "fecha_dispositivo") val fechaDispositivo: String,
    val contenido: String,
    val hash: String,
    val estado: String = EstadoOperacion.PENDIENTE,
    val intentos: Int = 0,
    @ColumnInfo(name = "error_codigo") val errorCodigo: String? = null,
    @ColumnInfo(name = "error_mensaje") val errorMensaje: String? = null,
    /** Resultado del servidor (JSON) cuando hay recibo. */
    val recibo: String? = null,
    /** cursor_final del recibo: el efecto está en B cuando el cursor local lo alcanza. */
    @ColumnInfo(name = "cursor_recibo") val cursorRecibo: Long? = null,
    /** Entidad que el pull trae al integrar la operación (venta / operacion_inventario). */
    @ColumnInfo(name = "marcador_entidad") val marcadorEntidad: String? = null,
    @ColumnInfo(name = "marcador_id") val marcadorId: String? = null,
    @ColumnInfo(name = "creada_en_ms") val creadaEnMs: Long,
)

/** Delta de stock de una operación aún no integrada en la base B. */
@Entity(
    tableName = "efectos_pendientes",
    primaryKeys = ["operacion_id", "producto_id"],
    indices = [Index("producto_id")],
)
data class EfectoPendienteEntidad(
    @ColumnInfo(name = "operacion_id") val operacionId: String,
    @ColumnInfo(name = "producto_id") val productoId: String,
    val delta: Long,
)

/**
 * Estado local durable (fila única). Autoridad, cursor y contadores se guardan aquí y
 * se actualizan en la misma transacción que la operación que los consume.
 */
@Entity(tableName = "estado_local")
data class EstadoLocalEntidad(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "estado_control") val estadoControl: String = "SIN_PERMISO",
    val epoca: Long = 0,
    val generacion: String? = null,
    @ColumnInfo(name = "transferencia_id") val transferenciaId: String? = null,
    @ColumnInfo(name = "ultima_secuencia") val ultimaSecuencia: Long = 0,
    @ColumnInfo(name = "motivo_control") val motivoControl: String? = null,
    val cursor: Long = 0,
    @ColumnInfo(name = "bootstrap_aplicado") val bootstrapAplicado: Boolean = false,
    @ColumnInfo(name = "dispositivo_id") val dispositivoId: String? = null,
    @ColumnInfo(name = "nombre_dispositivo") val nombreDispositivo: String? = null,
    @ColumnInfo(name = "prefijo_codigo") val prefijoCodigo: String? = null,
    @ColumnInfo(name = "contador_producto") val contadorProducto: Long = 0,
    @ColumnInfo(name = "contador_venta") val contadorVenta: Long = 0,
    @ColumnInfo(name = "nombre_usuario") val nombreUsuario: String? = null,
    @ColumnInfo(name = "debe_cambiar_password") val debeCambiarPassword: Boolean = false,
    @ColumnInfo(name = "nombre_negocio") val nombreNegocio: String = "MotoStock",
    @ColumnInfo(name = "ultima_sync_ms") val ultimaSyncMs: Long? = null,
    @ColumnInfo(name = "ultimo_error_sync") val ultimoErrorSync: String? = null,
)

/** Producto con stock proyectado (B + P). */
data class ProductoProyectado(
    @Embedded val producto: ProductoEntidad,
    @ColumnInfo(name = "stock_proyectado") val stockProyectado: Long,
    @ColumnInfo(name = "version_stock_proyectada") val versionStockProyectada: Long,
)

data class ResumenCola(
    val pendientes: Int,
    val conflictos: Int,
    val errores: Int,
)
