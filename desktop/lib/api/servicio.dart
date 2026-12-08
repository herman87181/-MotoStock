import 'dart:typed_data';

import 'api_client.dart';
import '../state/diario_ventas.dart';
import 'models.dart';

/// Operaciones tipadas sobre la API central.
class Servicio {
  Servicio(this.api);

  final ApiClient api;

  Future<Sesion> iniciarSesion({
    required String usuario,
    required String password,
    required String nombreDispositivo,
    String? dispositivoId,
  }) async {
    final cuerpo = await api.post(
      '/auth/login',
      auth: false,
      body: {
        'nombre_usuario': usuario,
        'password': password,
        'dispositivo': {
          'id': ?dispositivoId,
          'tipo': 'DESKTOP',
          'nombre': nombreDispositivo,
        },
      },
    );
    final sesion = Sesion.desde(cuerpo);
    api.aplicarSesion(sesion);
    return sesion;
  }

  Future<Sesion> renovar(String refreshToken) async {
    final cuerpo = await api.post(
      '/auth/refresh',
      auth: false,
      body: {'refresh_token': refreshToken},
    );
    final sesion = Sesion.desde(cuerpo);
    api.aplicarSesion(sesion);
    return sesion;
  }

  Future<void> cerrarSesion() async {
    try {
      await api.post('/auth/logout');
    } finally {
      api.limpiar();
    }
  }

  Future<Configuracion> configuracion() async =>
      Configuracion.desde(await api.get('/configuracion'));

  Future<Configuracion> editarConfiguracion({
    required String nombre,
    required int version,
  }) async => Configuracion.desde(
    await api.patch(
      '/configuracion',
      comercial: true,
      body: {'version_esperada': version, 'nombre_negocio': nombre},
    ),
  );

  Future<List<Categoria>> categorias({String? buscar, bool? activo}) async {
    final cuerpo = await api.get(
      '/categorias',
      query: {'buscar': buscar, 'activo': activo, 'limite': 200},
    );
    return (cuerpo['items'] as List)
        .map(Categoria.desde)
        .toList(growable: false);
  }

  Future<Categoria> crearCategoria(String nombre) async => Categoria.desde(
    await api.post(
      '/categorias',
      comercial: true,
      body: {'id': nuevoUuid(), 'nombre': nombre},
    ),
  );

  Future<List<Producto>> productos({
    String? buscar,
    String? categoriaId,
    bool? activo,
    int limite = 200,
  }) async {
    final cuerpo = await api.get(
      '/productos',
      query: {
        'buscar': buscar,
        'categoria_id': categoriaId,
        'activo': activo,
        'limite': limite,
      },
    );
    return (cuerpo['items'] as List)
        .map(Producto.desde)
        .toList(growable: false);
  }

  Future<Producto> producto(String id) async =>
      Producto.desde(await api.get('/productos/$id'));

  Future<Producto?> buscarCodigo(String codigo) async {
    final cuerpo = await api.get('/codigos/buscar', query: {'codigo': codigo});
    if (cuerpo == null) return null;
    return Producto.desde(cuerpo['producto']);
  }

  Future<Producto> crearProducto({
    required String categoriaId,
    required String nombre,
    required int precioCentimos,
    int stockInicial = 0,
    String? marca,
    String? numeroParte,
    String? descripcion,
    int? stockMinimo,
  }) async {
    final cuerpo = await api.post(
      '/productos',
      comercial: true,
      body: {
        'id': nuevoUuid(),
        'categoria_id': categoriaId,
        'nombre': nombre,
        'precio_venta_centimos': precioCentimos,
        'stock_inicial': stockInicial,
        if (marca != null && marca.isNotEmpty) 'marca': marca,
        if (numeroParte != null && numeroParte.isNotEmpty)
          'numero_parte': numeroParte,
        if (descripcion != null && descripcion.isNotEmpty)
          'descripcion': descripcion,
        'stock_minimo': ?stockMinimo,
      },
    );
    return Producto.desde(cuerpo);
  }

  Future<Producto> editarProducto({
    required Producto producto,
    String? nombre,
    int? precioCentimos,
    String? marca,
    String? numeroParte,
    String? descripcion,
    int? stockMinimo,
  }) async {
    final cambios = <String, dynamic>{'version_esperada': producto.version};
    if (nombre != null) cambios['nombre'] = nombre;
    if (precioCentimos != null) {
      cambios['precio_venta_centimos'] = precioCentimos;
    }
    if (marca != null) cambios['marca'] = marca;
    if (numeroParte != null) cambios['numero_parte'] = numeroParte;
    if (descripcion != null) cambios['descripcion'] = descripcion;
    if (stockMinimo != null) cambios['stock_minimo'] = stockMinimo;
    return Producto.desde(
      await api.patch(
        '/productos/${producto.id}',
        comercial: true,
        body: cambios,
      ),
    );
  }

  Future<Producto> desactivarProducto(Producto producto) async =>
      Producto.desde(
        await api.post(
          '/productos/${producto.id}/desactivar',
          comercial: true,
          body: {'version_esperada': producto.version},
        ),
      );

  Future<Producto> activarProducto(Producto producto) async => Producto.desde(
    await api.post(
      '/productos/${producto.id}/activar',
      comercial: true,
      body: {'version_esperada': producto.version},
    ),
  );

  Future<List<InventarioItem>> alertasStock() async {
    final cuerpo = await api.get('/inventario/alertas', query: {'limite': 200});
    return (cuerpo['items'] as List)
        .map(InventarioItem.desde)
        .toList(growable: false);
  }

  Future<List<InventarioItem>> inventario({
    String? buscar,
    bool stockBajo = false,
    bool agotado = false,
  }) async {
    final cuerpo = await api.get(
      '/inventario',
      query: {
        'buscar': buscar,
        'stock_bajo': stockBajo ? 'true' : null,
        'agotado': agotado ? 'true' : null,
        'limite': 200,
      },
    );
    return (cuerpo['items'] as List)
        .map(InventarioItem.desde)
        .toList(growable: false);
  }

  Future<void> registrarEntrada({
    required String productoId,
    required int cantidad,
    String? proveedor,
    String? motivo,
  }) async {
    await api.post(
      '/inventario/entradas',
      comercial: true,
      body: {
        'id': nuevoUuid(),
        'proveedor': proveedor,
        'motivo': motivo,
        'productos': [
          {'producto_id': productoId, 'cantidad': cantidad},
        ],
      },
    );
  }

  Future<void> registrarSalida({
    required String productoId,
    required int cantidad,
    required String motivo,
    required String tipo,
  }) async {
    await api.post(
      '/inventario/salidas',
      comercial: true,
      body: {
        'id': nuevoUuid(),
        'tipo': tipo,
        'motivo': motivo,
        'productos': [
          {'producto_id': productoId, 'cantidad': cantidad},
        ],
      },
    );
  }

  Future<void> registrarAjuste({
    required String productoId,
    required int delta,
    required int versionStock,
    required String motivo,
  }) async {
    await api.post(
      '/inventario/ajustes',
      comercial: true,
      body: {
        'id': nuevoUuid(),
        'motivo': motivo,
        'productos': [
          {
            'producto_id': productoId,
            'delta': delta,
            'version_stock': versionStock,
          },
        ],
      },
    );
  }

  Future<List<VentaResumen>> ventas({String? desde, String? hasta}) async {
    final cuerpo = await api.get(
      '/ventas',
      query: {'desde': desde, 'hasta': hasta, 'limite': 200},
    );
    return (cuerpo['items'] as List)
        .map(VentaResumen.desde)
        .toList(growable: false);
  }

  Future<Venta> venta(String id) async =>
      Venta.desde(await api.get('/ventas/$id'));

  /// Cuerpo de una venta nueva. El ID lo asigna el diario de confirmación.
  static Map<String, dynamic> cuerpoVenta({
    required List<LineaVenta> lineas,
    required int descuentoCentimos,
    required List<Map<String, dynamic>> pagos,
    bool confirmarTotalCero = false,
  }) => {
    'productos': lineas
        .map(
          (linea) => {
            'producto_id': linea.productoId,
            'cantidad': linea.cantidad,
            'precio_unitario_centimos': linea.precioUnitarioCentimos,
            'version_producto': linea.versionProducto,
          },
        )
        .toList(),
    'descuento_centimos': descuentoCentimos,
    'confirmar_total_cero': confirmarTotalCero,
    'pagos': pagos,
  };

  /// Envía exactamente la operación registrada en el diario.
  Future<dynamic> enviarVenta(VentaPendiente pendiente) => api.post(
    '/ventas',
    comercial: true,
    idempotencyKey: pendiente.clave,
    controlVersion: pendiente.versionControl,
    generacion: pendiente.generacion,
    body: pendiente.cuerpo,
  );

  Future<void> anularVenta({
    required Venta venta,
    required String motivo,
  }) async {
    await api.post(
      '/ventas/${venta.id}/anular',
      comercial: true,
      body: {
        'id_anulacion': nuevoUuid(),
        'motivo': motivo,
        'detalles': venta.detalles
            .map(
              (detalle) => {
                'detalle_venta_id': detalle.id,
                'cantidad': detalle.cantidad,
                'reingresa_stock': true,
              },
            )
            .toList(),
        'reembolsos': venta.pagos
            .map(
              (pago) => {
                'metodo': pago.metodo,
                'importe_centimos': pago.importeCentimos,
              },
            )
            .toList(),
      },
    );
  }

  Future<ReporteDiario> reporteDiario(String fecha) async =>
      ReporteDiario.desde(
        await api.get('/reportes/ventas-diarias', query: {'fecha': fecha}),
      );

  Future<List<KardexItem>> kardex(String productoId, {int limite = 100}) async {
    final cuerpo = await api.get(
      '/productos/$productoId/kardex',
      query: {'limite': limite},
    );
    return (cuerpo['items'] as List)
        .map(KardexItem.desde)
        .toList(growable: false);
  }

  Future<void> cambiarPassword({
    required String actual,
    required String nuevo,
  }) async {
    await api.post(
      '/auth/change-password',
      body: {'password_actual': actual, 'password_nuevo': nuevo},
    );
  }

  Future<TokenVinculacion> crearTokenVinculacion() async =>
      TokenVinculacion.desde(
        await api.post('/dispositivos/vinculaciones/token'),
      );

  Future<Vinculacion?> vinculacionActual() async {
    final cuerpo = await api.get('/dispositivos/vinculaciones');
    final datos = cuerpo['vinculacion'];
    return datos == null ? null : Vinculacion.desde(datos);
  }

  Future<ControlInfo> controlStatus() async =>
      ControlInfo.desde(await api.get('/control/status'));

  Future<List<DispositivoItem>> dispositivos() async {
    final cuerpo = await api.get('/dispositivos');
    return (cuerpo as List).map(DispositivoItem.desde).toList(growable: false);
  }

  Future<ControlInfo> solicitarControl({
    required String transferenciaId,
    required String destinoId,
    required int versionEsperada,
  }) async => ControlInfo.desde(
    await api.post(
      '/control/request',
      body: {
        'transferencia_id': transferenciaId,
        'destino_id': destinoId,
        'version_esperada': versionEsperada,
        'generacion_servidor': api.generacionServidor,
      },
    ),
  );

  Future<ControlInfo> liberarControl({
    required String transferenciaId,
    required int versionControl,
    required bool sinPendientes,
  }) async => ControlInfo.desde(
    await api.post(
      '/control/release',
      body: {
        'transferencia_id': transferenciaId,
        'version_control': versionControl,
        'generacion_servidor': api.generacionServidor,
        'sin_pendientes': sinPendientes,
      },
    ),
  );

  Future<ControlInfo> activarControl({
    required String transferenciaId,
    required int versionControl,
    required int cursorAplicado,
  }) async => ControlInfo.desde(
    await api.post(
      '/control/activate',
      body: {
        'transferencia_id': transferenciaId,
        'version_control': versionControl,
        'generacion_servidor': api.generacionServidor,
        'cursor_aplicado': cursorAplicado,
      },
    ),
  );

  /// ADR-0006: la PC toma la autoridad inicial de forma explícita cuando
  /// ningún dispositivo la tiene (D05). Repetirla devuelve el mismo estado.
  Future<ControlInfo> activarControlInicial({
    required int versionControl,
    required int cursorAplicado,
  }) async => ControlInfo.desde(
    await api.post(
      '/control/activate-inicial',
      body: {
        'version_control': versionControl,
        'generacion_servidor': api.generacionServidor,
        'cursor_aplicado': cursorAplicado,
      },
    ),
  );

  /// ADR-0003 B: el origen cancela una transferencia que el destino no activó.
  Future<ControlInfo> cancelarControl({
    required String transferenciaId,
    required int versionControl,
    required String motivo,
  }) async => ControlInfo.desde(
    await api.post(
      '/control/cancel',
      body: {
        'transferencia_id': transferenciaId,
        'version_control': versionControl,
        'generacion_servidor': api.generacionServidor,
        'motivo': motivo,
      },
    ),
  );

  Future<Uint8List> comprobantePdf(String ventaId) async {
    final respuesta = await api.descargar('/ventas/$ventaId/comprobante');
    return respuesta.bodyBytes;
  }

  Future<Uint8List> etiquetasPdf({
    required String productoId,
    required String codigoId,
    required int cantidad,
  }) async {
    final respuesta = await api.descargarPost(
      '/documentos/etiquetas',
      body: {
        'items': [
          {
            'producto_id': productoId,
            'codigo_id': codigoId,
            'cantidad': cantidad,
          },
        ],
      },
    );
    return respuesta.bodyBytes;
  }

  Future<Uint8List> inventarioXlsx() async {
    final respuesta = await api.descargar('/reportes/inventario.xlsx');
    return respuesta.bodyBytes;
  }
}
