package com.motostock.mobile.datos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

private const val PROYECCION = """
    SELECT p.*,
        p.stock_base + COALESCE((SELECT SUM(e.delta) FROM efectos_pendientes e WHERE e.producto_id = p.id), 0)
            AS stock_proyectado,
        p.version_stock + (SELECT COUNT(*) FROM efectos_pendientes e WHERE e.producto_id = p.id)
            AS version_stock_proyectada
    FROM productos p
"""

@Dao
interface DaoMotoStock {
    // ---------- Estado local ----------
    @Query("SELECT * FROM estado_local WHERE id = 1")
    suspend fun estado(): EstadoLocalEntidad?

    @Query("SELECT * FROM estado_local WHERE id = 1")
    fun observarEstado(): Flow<EstadoLocalEntidad?>

    @Upsert
    suspend fun guardarEstado(estado: EstadoLocalEntidad)

    // ---------- Catálogo (B + proyección) ----------
    @Query(
        PROYECCION + """
        WHERE (:texto = '' OR p.nombre LIKE '%' || :texto || '%' OR p.codigo_interno LIKE '%' || :texto || '%'
            OR p.marca LIKE '%' || :texto || '%' OR p.numero_parte LIKE '%' || :texto || '%')
        ORDER BY p.nombre COLLATE NOCASE
        """,
    )
    fun observarProductos(texto: String): Flow<List<ProductoProyectado>>

    @Query("$PROYECCION WHERE p.id = :id")
    suspend fun productoProyectado(id: String): ProductoProyectado?

    @Query("$PROYECCION WHERE p.id IN (:ids)")
    suspend fun productosProyectados(ids: List<String>): List<ProductoProyectado>

    @Query(
        PROYECCION + """
        WHERE p.id IN (SELECT c.producto_id FROM codigos c WHERE c.activo = 1 AND c.codigo IN (:variantes))
           OR p.codigo_interno IN (:variantes)
        LIMIT 1
        """,
    )
    suspend fun buscarPorCodigo(variantes: List<String>): ProductoProyectado?

    @Query("SELECT COUNT(*) FROM codigos WHERE activo = 1 AND codigo IN (:variantes)")
    suspend fun contarCodigos(variantes: List<String>): Int

    @Query("$PROYECCION WHERE p.activo = 1 ORDER BY p.nombre COLLATE NOCASE")
    suspend fun productosActivos(): List<ProductoProyectado>

    @Upsert
    suspend fun guardarProducto(producto: ProductoEntidad)

    @Query("SELECT * FROM productos WHERE id = :id")
    suspend fun producto(id: String): ProductoEntidad?

    @Upsert
    suspend fun guardarCodigos(codigos: List<CodigoEntidad>)

    @Query("UPDATE codigos SET activo = 0 WHERE id = :id")
    suspend fun desactivarCodigo(id: String)

    @Query("DELETE FROM codigos WHERE producto_id = :productoId")
    suspend fun borrarCodigosDe(productoId: String)

    @Query("SELECT * FROM codigos WHERE id = :id")
    suspend fun codigo(id: String): CodigoEntidad?

    @Query("SELECT * FROM codigos WHERE producto_id = :productoId ORDER BY tipo, codigo")
    suspend fun codigosDe(productoId: String): List<CodigoEntidad>

    @Upsert
    suspend fun guardarCategoria(categoria: CategoriaEntidad)

    @Query("SELECT * FROM categorias ORDER BY nombre COLLATE NOCASE")
    fun observarCategorias(): Flow<List<CategoriaEntidad>>

    // ---------- Ventas ----------
    @Upsert
    suspend fun guardarVenta(venta: VentaEntidad)

    @Upsert
    suspend fun guardarDetallesVenta(detalles: List<DetalleVentaEntidad>)

    @Upsert
    suspend fun guardarPagosVenta(pagos: List<PagoVentaEntidad>)

    @Query("DELETE FROM detalles_venta WHERE venta_id = :ventaId")
    suspend fun borrarDetallesVenta(ventaId: String)

    @Query("DELETE FROM pagos_venta WHERE venta_id = :ventaId")
    suspend fun borrarPagosVenta(ventaId: String)

    @Query("SELECT * FROM ventas ORDER BY fecha DESC")
    fun observarVentas(): Flow<List<VentaEntidad>>

    @Query("SELECT * FROM ventas WHERE id = :id")
    suspend fun venta(id: String): VentaEntidad?

    @Query("SELECT * FROM detalles_venta WHERE venta_id = :ventaId")
    suspend fun detallesVenta(ventaId: String): List<DetalleVentaEntidad>

    @Query("SELECT * FROM pagos_venta WHERE venta_id = :ventaId")
    suspend fun pagosVenta(ventaId: String): List<PagoVentaEntidad>

    /** Solo 30 días de ventas sincronizadas; las locales pendientes se conservan siempre. */
    @Query(
        "DELETE FROM detalles_venta WHERE venta_id IN (" +
            "SELECT id FROM ventas WHERE origen_local = 0 AND datetime(fecha) < datetime(:limite))",
    )
    suspend fun podarDetallesVenta(limite: String)

    @Query(
        "DELETE FROM pagos_venta WHERE venta_id IN (" +
            "SELECT id FROM ventas WHERE origen_local = 0 AND datetime(fecha) < datetime(:limite))",
    )
    suspend fun podarPagosVenta(limite: String)

    @Query(
        "DELETE FROM ventas WHERE origen_local = 0 AND datetime(fecha) < datetime(:limite)",
    )
    suspend fun podarVentas(limite: String)

    // ---------- Conteos ----------
    @Upsert
    suspend fun guardarConteo(conteo: ConteoEntidad)

    @Upsert
    suspend fun guardarDetallesConteo(detalles: List<DetalleConteoEntidad>)

    @Query("DELETE FROM detalles_conteo WHERE conteo_id = :conteoId")
    suspend fun borrarDetallesConteo(conteoId: String)

    @Query("SELECT * FROM conteos WHERE id = :id")
    suspend fun conteo(id: String): ConteoEntidad?

    @Query("SELECT * FROM conteos WHERE estado = 'EN_CURSO' ORDER BY iniciado_en DESC")
    fun observarConteosAbiertos(): Flow<List<ConteoEntidad>>

    @Query("SELECT * FROM detalles_conteo WHERE conteo_id = :conteoId")
    suspend fun detallesConteo(conteoId: String): List<DetalleConteoEntidad>

    @Query("SELECT * FROM detalles_conteo WHERE conteo_id = :conteoId")
    fun observarDetallesConteo(conteoId: String): Flow<List<DetalleConteoEntidad>>

    // ---------- Cola (P) ----------
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertarOperacion(operacion: OperacionEntidad)

    @Update
    suspend fun actualizarOperacion(operacion: OperacionEntidad)

    @Query("SELECT * FROM operaciones WHERE id = :id")
    suspend fun operacion(id: String): OperacionEntidad?

    /** Operaciones aún no sincronizadas en orden de envío (época, secuencia). */
    @Query(
        """SELECT * FROM operaciones WHERE estado IN ('PENDIENTE','ENVIANDO','ERROR','CONFLICTO')
           ORDER BY epoca, secuencia_local""",
    )
    suspend fun noSincronizadasEnOrden(): List<OperacionEntidad>

    /** ADR-0003 C: operaciones pendientes de otra época que el propietario debe decidir. */
    @Query(
        """SELECT * FROM operaciones WHERE error_codigo = 'EPOCA_ANTERIOR'
           AND estado IN ('PENDIENTE','ENVIANDO') ORDER BY epoca, secuencia_local""",
    )
    suspend fun deEpocaAnterior(): List<OperacionEntidad>

    @Query(
        """SELECT COUNT(*) FROM operaciones WHERE error_codigo = 'EPOCA_ANTERIOR'
           AND estado IN ('PENDIENTE','ENVIANDO')""",
    )
    fun observarCantidadEpocaAnterior(): Flow<Int>

    @Query("UPDATE ventas SET estado = :estado WHERE id = :id")
    suspend fun cambiarEstadoVenta(id: String, estado: String)

    @Query("UPDATE ventas SET estado = :estado WHERE id = :id AND origen_local = 1")
    suspend fun cambiarEstadoVentaLocal(id: String, estado: String)

    @Query("UPDATE productos SET activo = 0 WHERE id = :id AND origen_local = 1")
    suspend fun desactivarProductoLocal(id: String)

    @Query("UPDATE categorias SET activo = 0 WHERE id = :id AND origen_local = 1")
    suspend fun desactivarCategoriaLocal(id: String)

    @Query("UPDATE conteos SET estado = 'CANCELADO' WHERE id = :id AND origen_local = 1")
    suspend fun cancelarConteoLocal(id: String)

    @Query("SELECT * FROM operaciones WHERE estado = 'CONFLICTO' ORDER BY epoca, secuencia_local")
    suspend fun enConflicto(): List<OperacionEntidad>

    @Query("SELECT * FROM operaciones ORDER BY epoca DESC, secuencia_local DESC LIMIT :limite")
    fun observarOperaciones(limite: Int): Flow<List<OperacionEntidad>>

    @Query("SELECT * FROM operaciones ORDER BY epoca DESC, secuencia_local DESC")
    suspend fun todasLasOperaciones(): List<OperacionEntidad>

    @Query(
        """SELECT
            COALESCE(SUM(CASE WHEN estado IN ('PENDIENTE','ENVIANDO','ACK_RECIBIDO') THEN 1 ELSE 0 END), 0) AS pendientes,
            COALESCE(SUM(CASE WHEN estado = 'CONFLICTO' THEN 1 ELSE 0 END), 0) AS conflictos,
            COALESCE(SUM(CASE WHEN estado = 'ERROR' THEN 1 ELSE 0 END), 0) AS errores
           FROM operaciones""",
    )
    fun observarResumen(): Flow<ResumenCola>

    @Query("SELECT COUNT(*) FROM operaciones WHERE estado NOT IN ('SINCRONIZADA', 'NO_OCURRIDA')")
    suspend fun contarNoSincronizadas(): Int

    @Query("SELECT COUNT(*) FROM operaciones WHERE epoca = :epoca AND estado NOT IN ('SINCRONIZADA', 'ACK_RECIBIDO', 'NO_OCURRIDA')")
    suspend fun contarSinReciboDeEpoca(epoca: Long): Int

    @Query("SELECT COALESCE(MAX(secuencia_local), 0) FROM operaciones WHERE epoca = :epoca")
    suspend fun maxSecuenciaDeEpoca(epoca: Long): Long

    @Query("SELECT * FROM operaciones WHERE estado = 'ACK_RECIBIDO' AND cursor_recibo <= :cursor")
    suspend fun ackIntegrables(cursor: Long): List<OperacionEntidad>

    @Query(
        """SELECT * FROM operaciones WHERE marcador_entidad = :entidad AND marcador_id = :entidadId
           AND estado != 'SINCRONIZADA'""",
    )
    suspend fun operacionPorMarcador(entidad: String, entidadId: String): OperacionEntidad?

    /** Operaciones aún no confirmadas por el servidor que tocan un registro (por su ID). */
    @Query(
        """SELECT COUNT(*) FROM operaciones WHERE estado IN ('PENDIENTE','ENVIANDO','ERROR','CONFLICTO')
           AND contenido LIKE '%' || :entidadId || '%'""",
    )
    suspend fun contarNoConfirmadasQueMencionan(entidadId: String): Int

    // ---------- Efectos pendientes ----------
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertarEfectos(efectos: List<EfectoPendienteEntidad>)

    @Query("DELETE FROM efectos_pendientes WHERE operacion_id = :operacionId")
    suspend fun retirarEfectos(operacionId: String): Int

    @Query("SELECT COUNT(*) FROM efectos_pendientes WHERE operacion_id = :operacionId")
    suspend fun contarEfectos(operacionId: String): Int

    @Query("SELECT COUNT(*) FROM efectos_pendientes")
    suspend fun contarTodosEfectos(): Int

    // ---------- Bootstrap ----------
    @Query("DELETE FROM productos")
    suspend fun borrarProductos()

    @Query("DELETE FROM codigos")
    suspend fun borrarCodigos()

    @Query("DELETE FROM categorias")
    suspend fun borrarCategorias()

    @Query("DELETE FROM ventas")
    suspend fun borrarVentas()

    @Query("DELETE FROM detalles_venta")
    suspend fun borrarTodosDetallesVenta()

    @Query("DELETE FROM pagos_venta")
    suspend fun borrarTodosPagosVenta()

    @Query("DELETE FROM conteos")
    suspend fun borrarConteos()

    @Query("DELETE FROM detalles_conteo")
    suspend fun borrarTodosDetallesConteo()
}
