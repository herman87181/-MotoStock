import 'dart:convert';
import 'dart:typed_data';

import 'api_client.dart';
import 'api_exception.dart';
import '../state/almacen.dart';
import '../state/diario_ventas.dart';
import 'models.dart';

/// Operaciones tipadas sobre la API central.
class Servicio {
  Servicio(this.api, {Almacen? almacenInciertas})
    // ignore: prefer_initializing_formals — los parámetros con nombre no pueden ser privados.
    : _almacenInciertas = almacenInciertas;

  final ApiClient api;

  /// Altas cuyo resultado quedó incierto (sin respuesta, 5xx, 408, 429...), por
  /// ruta y contenido. Reintentar el mismo contenido reutiliza la clave y el ID,
  /// así el servidor devuelve el recibo guardado en vez de aplicar dos veces
  /// (RN-67). Se persisten en disco para sobrevivir a un reinicio de la app; las
  /// ventas usan su propio diario.
  final Almacen? _almacenInciertas;
  final Map<String, _Incierta> _inciertas = {};
  bool _inciertasCargadas = false;

  static const Duration _vigenciaInciertas = Duration(days: 7);

  Future<void> _asegurarInciertas() async {
    if (_inciertasCargadas) return;
    _inciertasCargadas = true;
    final almacen = _almacenInciertas;
    if (almacen == null) return;
    final datos = await almacen.leer();
    final lista = datos?['operaciones'];
    if (lista is! List) return;
    final limite = DateTime.now().toUtc().subtract(_vigenciaInciertas);
    for (final item in lista) {
      final incierta = _Incierta.desde(item);
      if (incierta == null || !incierta.guardadaEn.isAfter(limite)) continue;
      _inciertas[incierta.huella] = incierta;
    }
  }

  Future<void> _guardarInciertas() async {
    final almacen = _almacenInciertas;
    if (almacen == null) return;
    final limite = DateTime.now().toUtc().subtract(_vigenciaInciertas);
    _inciertas.removeWhere((_, i) => !i.guardadaEn.isAfter(limite));
    await almacen.escribirEstricto({
      'operaciones': [for (final i in _inciertas.values) i.aJson()],
    });
  }

  Future<dynamic> _postComercial(
    String path, {
    required Map<String, dynamic> contenido,
    String campoId = 'id',
  }) async {
    await _asegurarInciertas();
    final huella = '$path ${jsonEncode(contenido)}';
    final ids =
        _inciertas[huella]?.ids ?? (clave: nuevoUuid(), id: nuevoUuid());
    if (_inciertas[huella] == null) {
      _inciertas[huella] = _Incierta(
        huella: huella,
        clave: ids.clave,
        id: ids.id,
        guardadaEn: DateTime.now().toUtc(),
      );
      // Se persiste antes de enviar: si la app se cierra, el reintento usa lo mismo.
      try {
        await _guardarInciertas();
      } catch (_) {
        // Sin disco disponible: la clave sigue en memoria para esta sesión.
      }
    }
    try {
      final respuesta = await api.post(
        path,
        comercial: true,
        idempotencyKey: ids.clave,
        body: {campoId: ids.id, ...contenido},
      );
      await _olvidarIncierta(huella);
      return respuesta;
    } on ApiException catch (error) {
      if (error.esRechazoDefinitivo) await _olvidarIncierta(huella);
      rethrow;
    }
  }

  Future<void> _olvidarIncierta(String huella) async {
    if (_inciertas.remove(huella) == null) return;
    try {
      await _guardarInciertas();
    } catch (_) {
      // El resultado ya se conoce; un residuo en disco solo reutiliza la clave,
      // que el servidor respondería con el mismo recibo.
    }
  }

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
    await _postComercial('/categorias', contenido: {'nombre': nombre}),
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

  /// Asocia un código de barras existente (validado igual que el servidor).
  Future<Codigo> asociarCodigo({
    required Producto producto,
    required String codigo,
    required String formato,
  }) async => Codigo.desde(
    await _postComercial(
      '/productos/${producto.id}/codigos',
      contenido: {
        'codigo': codigo,
        'formato': formato,
        'version_esperada': producto.version,
      },
    ),
  );

  Future<Codigo> desactivarCodigo(Codigo codigo) async => Codigo.desde(
    await api.post(
      '/codigos/${codigo.id}/desactivar',
      comercial: true,
      body: {'version_esperada': codigo.version},
    ),
  );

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
    final cuerpo = await _postComercial(
      '/productos',
      contenido: {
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
    await _postComercial(
      '/inventario/entradas',
      contenido: {
        'proveedor': proveedor,
        'motivo': motivo,
        'productos': [
          {'producto_id': productoId, 'cantidad': cantidad},
        ],
      },
    );
  }

  /// Entrada de mercadería con varios productos en una sola operación.
  Future<void> registrarEntradaVarios({
    required List<({String productoId, int cantidad})> lineas,
    String? proveedor,
    String? motivo,
  }) async {
    await _postComercial(
      '/inventario/entradas',
      contenido: {
        'proveedor': proveedor,
        'motivo': motivo,
        'productos': [
          for (final linea in lineas)
            {'producto_id': linea.productoId, 'cantidad': linea.cantidad},
        ],
      },
    );
  }

  Future<List<Conteo>> conteos() async {
    final cuerpo = await api.get('/inventario/conteos', query: {'limite': 50});
    return (cuerpo['items'] as List).map(Conteo.desde).toList(growable: false);
  }

  Future<Conteo> conteo(String id) async =>
      Conteo.desde(await api.get('/inventario/conteos/$id'));

  Future<Conteo> iniciarConteo({
    required String tipo,
    List<String> productoIds = const [],
  }) async => Conteo.desde(
    await _postComercial(
      '/inventario/conteos',
      contenido: {
        'tipo': tipo,
        if (tipo == 'PARCIAL') 'producto_ids': productoIds,
      },
    ),
  );

  Future<Conteo> guardarConteo({
    required Conteo conteo,
    required Map<String, int?> cantidades,
  }) async => Conteo.desde(
    await api.patch(
      '/inventario/conteos/${conteo.id}/detalles',
      comercial: true,
      body: {
        'version_esperada': conteo.version,
        'detalles': [
          for (final entrada in cantidades.entries)
            {'producto_id': entrada.key, 'cantidad_contada': entrada.value},
        ],
      },
    ),
  );

  Future<Conteo> confirmarConteo({
    required Conteo conteo,
    required String motivo,
    required bool aceptarNoContados,
  }) async => Conteo.desde(
    await api.post(
      '/inventario/conteos/${conteo.id}/confirmar',
      comercial: true,
      body: {
        'version_esperada': conteo.version,
        'motivo': motivo,
        'aceptar_no_contados': aceptarNoContados,
      },
    ),
  );

  Future<Conteo> cancelarConteo(Conteo conteo) async => Conteo.desde(
    await api.post(
      '/inventario/conteos/${conteo.id}/cancelar',
      comercial: true,
      body: {'version_esperada': conteo.version},
    ),
  );

  Future<PaginaAuditoria> auditoria({
    String? accion,
    String? entidad,
    String? desde,
    String? hasta,
    String? cursor,
  }) async {
    final cuerpo = await api.get(
      '/auditoria',
      query: {
        'accion': accion,
        'entidad': entidad,
        'desde': desde,
        'hasta': hasta,
        'cursor': cursor,
        'limite': 50,
      },
    );
    return PaginaAuditoria(
      (cuerpo['items'] as List).map(EventoAuditoria.desde).toList(),
      cuerpo['siguiente_cursor']?.toString(),
    );
  }

  Future<void> registrarSalida({
    required String productoId,
    required int cantidad,
    required String motivo,
    required String tipo,
  }) async {
    await _postComercial(
      '/inventario/salidas',
      contenido: {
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
    await _postComercial(
      '/inventario/ajustes',
      contenido: {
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

  /// Anulación (RN-34): [detalles] indica por línea cuántas unidades vuelven
  /// aptas al stock (`reingresa_stock`) y cuántas no. Reembolsa los pagos.
  Future<void> anularVenta({
    required Venta venta,
    required String motivo,
    required List<Map<String, dynamic>> detalles,
  }) async {
    await _postComercial(
      '/ventas/${venta.id}/anular',
      campoId: 'id_anulacion',
      contenido: {
        'motivo': motivo,
        'detalles': detalles,
        'reembolsos': [
          for (final pago in venta.pagos)
            {'metodo': pago.metodo, 'importe_centimos': pago.importeCentimos},
        ],
      },
    );
  }

  Future<List<Devolucion>> devoluciones(String ventaId) async {
    final cuerpo = await api.get('/ventas/$ventaId/devoluciones');
    final lista = cuerpo is Map ? cuerpo['items'] : cuerpo;
    return (lista as List).map(Devolucion.desde).toList(growable: false);
  }

  /// Devolución parcial. [detalles]: detalle_venta_id, cantidad, reingresa_stock.
  /// El reembolso debe igualar el importe calculado con la fórmula de piso.
  Future<Devolucion> registrarDevolucion({
    required String ventaId,
    required String motivo,
    required List<Map<String, dynamic>> detalles,
    required List<Map<String, dynamic>> reembolsos,
  }) async => Devolucion.desde(
    await _postComercial(
      '/ventas/$ventaId/devoluciones',
      contenido: {
        'motivo': motivo,
        'detalles': detalles,
        'reembolsos': reembolsos,
      },
    ),
  );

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

  Future<void> revocarVinculacion(String id, String motivo) async {
    await api.post(
      '/dispositivos/vinculaciones/$id/revocar',
      body: {'motivo': motivo},
    );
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

/// Alta comercial persistida cuyo resultado quedó incierto.
class _Incierta {
  const _Incierta({
    required this.huella,
    required this.clave,
    required this.id,
    required this.guardadaEn,
  });

  final String huella;
  final String clave;
  final String id;
  final DateTime guardadaEn;

  ({String clave, String id}) get ids => (clave: clave, id: id);

  Map<String, dynamic> aJson() => {
    'huella': huella,
    'clave': clave,
    'id': id,
    'guardada_en': guardadaEn.toUtc().toIso8601String(),
  };

  static _Incierta? desde(dynamic json) {
    if (json is! Map) return null;
    final huella = json['huella'];
    final clave = json['clave'];
    final id = json['id'];
    if (huella is! String || clave is! String || id is! String) return null;
    final fecha = DateTime.tryParse(json['guardada_en']?.toString() ?? '');
    return _Incierta(
      huella: huella,
      clave: clave,
      id: id,
      guardadaEn: fecha?.toUtc() ?? DateTime.now().toUtc(),
    );
  }
}
