/// Modelos de datos de la API de MotoStock (céntimos enteros, sin `double`).
library;

/// Enteros del contrato (céntimos, cantidades, versiones). Un decimal es un
/// error de contrato: no se trunca en silencio.
int _entero(dynamic valor) {
  if (valor is int) return valor;
  if (valor is double) {
    throw FormatException('Se esperaba un entero y llegó $valor');
  }
  return int.parse(valor.toString());
}

int? _enteroOpcional(dynamic valor) => valor == null ? null : _entero(valor);

String _texto(dynamic valor) => valor?.toString() ?? '';

String? _textoOpcional(dynamic valor) => valor?.toString();

DateTime _fecha(dynamic valor) => DateTime.parse(valor.toString());

DateTime? _fechaOpcional(dynamic valor) =>
    valor == null ? null : DateTime.parse(valor.toString());

Map<String, dynamic> _mapa(dynamic valor) =>
    (valor as Map).cast<String, dynamic>();

List<dynamic> _lista(dynamic valor) => (valor as List?) ?? const [];

/// Formatea céntimos como soles peruanos sin usar punto flotante.
String soles(int centimos) {
  final negativo = centimos < 0;
  final absoluto = centimos.abs();
  final entero = absoluto ~/ 100;
  final decimales = absoluto % 100;
  final agrupado = entero.toString().replaceAllMapped(
    RegExp(r'\B(?=(\d{3})+(?!\d))'),
    (_) => ',',
  );
  final signo = negativo ? '-' : '';
  return '${signo}S/ $agrupado.${decimales.toString().padLeft(2, '0')}';
}

/// Texto editable sin símbolo para un importe en céntimos.
String solesEditable(int centimos) {
  final entero = centimos ~/ 100;
  final decimales = centimos % 100;
  return '$entero.${decimales.toString().padLeft(2, '0')}';
}

/// Convierte texto de soles a céntimos enteros sin coma flotante.
int? centimosDesdeTexto(String texto) {
  final limpio = texto.trim().replaceAll(' ', '').replaceAll(',', '.');
  if (limpio.isEmpty) return null;
  final partes = limpio.split('.');
  if (partes.length > 2) return null;
  final enteroTexto = partes[0].isEmpty ? '0' : partes[0];
  final decimalTexto = partes.length == 2 ? partes[1] : '';
  if (!RegExp(r'^\d+$').hasMatch(enteroTexto)) return null;
  if (decimalTexto.length > 2) return null;
  if (decimalTexto.isNotEmpty && !RegExp(r'^\d+$').hasMatch(decimalTexto)) {
    return null;
  }
  final entero = int.tryParse(enteroTexto);
  if (entero == null) return null;
  final decimales = int.parse(decimalTexto.padRight(2, '0'));
  return entero * 100 + decimales;
}

class Usuario {
  Usuario({
    required this.id,
    required this.nombreUsuario,
    required this.debeCambiarPassword,
  });

  final String id;
  final String nombreUsuario;
  final bool debeCambiarPassword;

  factory Usuario.desde(dynamic json) {
    final mapa = _mapa(json);
    return Usuario(
      id: _texto(mapa['id']),
      nombreUsuario: _texto(mapa['nombre_usuario']),
      debeCambiarPassword: mapa['debe_cambiar_password'] == true,
    );
  }
}

class Dispositivo {
  Dispositivo({
    required this.id,
    required this.nombre,
    required this.tipo,
    required this.activo,
    required this.prefijoCodigo,
    required this.contadorProducto,
    required this.contadorVenta,
  });

  final String id;
  final String nombre;
  final String tipo;
  final bool activo;
  final String prefijoCodigo;
  final int contadorProducto;
  final int contadorVenta;

  factory Dispositivo.desde(dynamic json) {
    final mapa = _mapa(json);
    return Dispositivo(
      id: _texto(mapa['id']),
      nombre: _texto(mapa['nombre']),
      tipo: _texto(mapa['tipo']),
      activo: mapa['activo'] == true,
      prefijoCodigo: _texto(mapa['prefijo_codigo']),
      contadorProducto: _entero(mapa['contador_producto'] ?? 0),
      contadorVenta: _entero(mapa['contador_venta'] ?? 0),
    );
  }
}

class ControlInfo {
  ControlInfo({
    required this.estado,
    required this.dispositivoAutorizadoId,
    required this.versionControl,
    required this.generacionServidor,
    required this.ultimoCursor,
    this.transferencia,
  });

  final String estado;
  final String? dispositivoAutorizadoId;
  final int versionControl;
  final String generacionServidor;
  final int ultimoCursor;
  final TransferenciaInfo? transferencia;

  bool get hayTransferencia => transferencia?.etapa != null;

  factory ControlInfo.desde(dynamic json) {
    final mapa = _mapa(json);
    return ControlInfo(
      estado: _texto(mapa['estado']),
      dispositivoAutorizadoId: _textoOpcional(
        mapa['dispositivo_autorizado_id'],
      ),
      versionControl: _entero(mapa['version_control'] ?? 0),
      generacionServidor: _texto(mapa['generacion_servidor']),
      ultimoCursor: _entero(mapa['ultimo_cursor'] ?? 0),
      transferencia: mapa['transferencia'] == null
          ? null
          : TransferenciaInfo.desde(mapa['transferencia']),
    );
  }
}

class TransferenciaInfo {
  TransferenciaInfo({
    required this.transferenciaId,
    required this.origenId,
    required this.destinoId,
    required this.etapa,
    required this.cursorRequerido,
    required this.secuenciaLiberada,
  });

  final String transferenciaId;
  final String? origenId;
  final String? destinoId;
  final String? etapa;
  final int? cursorRequerido;
  final int? secuenciaLiberada;

  factory TransferenciaInfo.desde(dynamic json) {
    final mapa = _mapa(json);
    return TransferenciaInfo(
      transferenciaId: _texto(mapa['transferencia_id']),
      origenId: _textoOpcional(mapa['origen_id']),
      destinoId: _textoOpcional(mapa['destino_id']),
      etapa: _textoOpcional(mapa['etapa']),
      cursorRequerido: _enteroOpcional(mapa['cursor_requerido']),
      secuenciaLiberada: _enteroOpcional(mapa['secuencia_liberada']),
    );
  }
}

class Sesion {
  Sesion({
    required this.accessToken,
    required this.refreshToken,
    required this.expiracion,
    required this.usuario,
    required this.dispositivo,
    required this.control,
  });

  final String accessToken;
  final String refreshToken;
  final DateTime expiracion;
  final Usuario usuario;
  final Dispositivo dispositivo;
  final ControlInfo control;

  factory Sesion.desde(dynamic json) {
    final mapa = _mapa(json);
    return Sesion(
      accessToken: _texto(mapa['access_token']),
      refreshToken: _texto(mapa['refresh_token']),
      expiracion: _fecha(mapa['expiracion']),
      usuario: Usuario.desde(mapa['usuario']),
      dispositivo: Dispositivo.desde(mapa['dispositivo']),
      control: ControlInfo.desde(mapa['control']),
    );
  }

  Map<String, dynamic> aJson() => {
    'access_token': accessToken,
    'refresh_token': refreshToken,
    'expiracion': expiracion.toIso8601String(),
    'usuario': {
      'id': usuario.id,
      'nombre_usuario': usuario.nombreUsuario,
      'debe_cambiar_password': usuario.debeCambiarPassword,
    },
    'dispositivo': {
      'id': dispositivo.id,
      'nombre': dispositivo.nombre,
      'tipo': dispositivo.tipo,
      'activo': dispositivo.activo,
      'prefijo_codigo': dispositivo.prefijoCodigo,
      'contador_producto': dispositivo.contadorProducto,
      'contador_venta': dispositivo.contadorVenta,
    },
    'control': {
      'estado': control.estado,
      'dispositivo_autorizado_id': control.dispositivoAutorizadoId,
      'version_control': control.versionControl,
      'generacion_servidor': control.generacionServidor,
      'ultimo_cursor': control.ultimoCursor,
    },
  };
}

class Categoria {
  Categoria({
    required this.id,
    required this.nombre,
    required this.descripcion,
    required this.activo,
    required this.version,
  });

  final String id;
  final String nombre;
  final String? descripcion;
  final bool activo;
  final int version;

  factory Categoria.desde(dynamic json) {
    final mapa = _mapa(json);
    return Categoria(
      id: _texto(mapa['id']),
      nombre: _texto(mapa['nombre']),
      descripcion: _textoOpcional(mapa['descripcion']),
      activo: mapa['activo'] == true,
      version: _entero(mapa['version'] ?? 1),
    );
  }
}

class Codigo {
  Codigo({
    required this.id,
    required this.productoId,
    required this.codigo,
    required this.formato,
    required this.activo,
    required this.version,
  });

  final String id;
  final String productoId;
  final String codigo;
  final String formato;
  final bool activo;
  final int version;

  factory Codigo.desde(dynamic json) {
    final mapa = _mapa(json);
    return Codigo(
      id: _texto(mapa['id']),
      productoId: _texto(mapa['producto_id']),
      codigo: _texto(mapa['codigo']),
      formato: _texto(mapa['formato']),
      activo: mapa['activo'] == true,
      version: _entero(mapa['version'] ?? 1),
    );
  }
}

class Producto {
  Producto({
    required this.id,
    required this.categoriaId,
    required this.codigoInterno,
    required this.nombre,
    required this.marca,
    required this.numeroParte,
    required this.descripcion,
    required this.precioVentaCentimos,
    required this.stockActual,
    required this.stockMinimo,
    required this.activo,
    required this.version,
    required this.versionStock,
    required this.codigos,
  });

  final String id;
  final String categoriaId;
  final String codigoInterno;
  final String nombre;
  final String? marca;
  final String? numeroParte;
  final String? descripcion;
  final int precioVentaCentimos;
  final int stockActual;
  final int? stockMinimo;
  final bool activo;
  final int version;
  final int versionStock;
  final List<Codigo> codigos;

  bool get stockBajo =>
      stockActual == 0 || (stockMinimo != null && stockActual <= stockMinimo!);

  factory Producto.desde(dynamic json) {
    final mapa = _mapa(json);
    return Producto(
      id: _texto(mapa['id']),
      categoriaId: _texto(mapa['categoria_id']),
      codigoInterno: _texto(mapa['codigo_interno']),
      nombre: _texto(mapa['nombre']),
      marca: _textoOpcional(mapa['marca']),
      numeroParte: _textoOpcional(mapa['numero_parte']),
      descripcion: _textoOpcional(mapa['descripcion']),
      precioVentaCentimos: _entero(mapa['precio_venta_centimos'] ?? 0),
      stockActual: _entero(mapa['stock_actual'] ?? 0),
      stockMinimo: _enteroOpcional(mapa['stock_minimo']),
      activo: mapa['activo'] == true,
      version: _entero(mapa['version'] ?? 1),
      versionStock: _entero(mapa['version_stock'] ?? 1),
      codigos: _lista(mapa['codigos']).map(Codigo.desde).toList(),
    );
  }
}

class InventarioItem {
  InventarioItem({
    required this.productoId,
    required this.codigoInterno,
    required this.nombre,
    required this.stockActual,
    required this.stockMinimo,
    required this.activo,
    required this.versionStock,
  });

  final String productoId;
  final String codigoInterno;
  final String nombre;
  final int stockActual;
  final int? stockMinimo;
  final bool activo;
  final int versionStock;

  bool get agotado => stockActual == 0;

  factory InventarioItem.desde(dynamic json) {
    final mapa = _mapa(json);
    return InventarioItem(
      productoId: _texto(mapa['producto_id']),
      codigoInterno: _texto(mapa['codigo_interno']),
      nombre: _texto(mapa['nombre']),
      stockActual: _entero(mapa['stock_actual'] ?? 0),
      stockMinimo: _enteroOpcional(mapa['stock_minimo']),
      activo: mapa['activo'] == true,
      versionStock: _entero(mapa['version_stock'] ?? 1),
    );
  }
}

class LineaVenta {
  LineaVenta({
    required this.productoId,
    required this.nombre,
    required this.codigo,
    required this.cantidad,
    required this.precioUnitarioCentimos,
    required this.versionProducto,
  });

  final String productoId;
  final String nombre;
  final String codigo;
  final int cantidad;
  final int precioUnitarioCentimos;
  final int versionProducto;

  int get subtotalCentimos => cantidad * precioUnitarioCentimos;
}

class MetodoReporte {
  MetodoReporte({
    required this.metodo,
    required this.cobradoCentimos,
    required this.reembolsadoCentimos,
    required this.netoCentimos,
  });

  final String metodo;
  final int cobradoCentimos;
  final int reembolsadoCentimos;
  final int netoCentimos;

  factory MetodoReporte.desde(dynamic json) {
    final mapa = _mapa(json);
    return MetodoReporte(
      metodo: _texto(mapa['metodo']),
      cobradoCentimos: _entero(mapa['cobrado_centimos'] ?? 0),
      reembolsadoCentimos: _entero(mapa['reembolsado_centimos'] ?? 0),
      netoCentimos: _entero(mapa['neto_centimos'] ?? 0),
    );
  }
}

class ReporteDiario {
  ReporteDiario({
    required this.fecha,
    required this.ventasConfirmadas,
    required this.unidadesVendidas,
    required this.importeBrutoCentimos,
    required this.descuentosCentimos,
    required this.cobradoCentimos,
    required this.reembolsadoCentimos,
    required this.netoCentimos,
    required this.metodos,
  });

  final String fecha;
  final int ventasConfirmadas;
  final int unidadesVendidas;
  final int importeBrutoCentimos;
  final int descuentosCentimos;
  final int cobradoCentimos;
  final int reembolsadoCentimos;
  final int netoCentimos;
  final List<MetodoReporte> metodos;

  factory ReporteDiario.desde(dynamic json) {
    final mapa = _mapa(json);
    return ReporteDiario(
      fecha: _texto(mapa['fecha']),
      ventasConfirmadas: _entero(mapa['ventas_confirmadas'] ?? 0),
      unidadesVendidas: _entero(mapa['unidades_vendidas'] ?? 0),
      importeBrutoCentimos: _entero(mapa['importe_bruto_centimos'] ?? 0),
      descuentosCentimos: _entero(mapa['descuentos_centimos'] ?? 0),
      cobradoCentimos: _entero(mapa['cobrado_centimos'] ?? 0),
      reembolsadoCentimos: _entero(mapa['reembolsado_centimos'] ?? 0),
      netoCentimos: _entero(mapa['neto_centimos'] ?? 0),
      metodos: _lista(mapa['metodos']).map(MetodoReporte.desde).toList(),
    );
  }
}

class VentaResumen {
  VentaResumen({
    required this.id,
    required this.codigoVenta,
    required this.fecha,
    required this.estado,
    required this.totalCentimos,
    required this.unidades,
    required this.metodos,
  });

  final String id;
  final String codigoVenta;
  final DateTime fecha;
  final String estado;
  final int totalCentimos;
  final int unidades;
  final List<String> metodos;

  factory VentaResumen.desde(dynamic json) {
    final mapa = _mapa(json);
    return VentaResumen(
      id: _texto(mapa['id']),
      codigoVenta: _texto(mapa['codigo_venta']),
      fecha: _fecha(mapa['fecha']),
      estado: _texto(mapa['estado']),
      totalCentimos: _entero(mapa['total_centimos'] ?? 0),
      unidades: _entero(mapa['unidades'] ?? 0),
      metodos: _lista(mapa['metodos']).map((e) => e.toString()).toList(),
    );
  }
}

class DetalleVenta {
  DetalleVenta({
    required this.id,
    required this.productoId,
    required this.nombreProducto,
    required this.codigoProducto,
    required this.cantidad,
    required this.precioUnitarioCentimos,
    required this.subtotalCentimos,
    required this.descuentoAsignadoCentimos,
    required this.totalCentimos,
  });

  final String id;
  final String productoId;
  final String nombreProducto;
  final String codigoProducto;
  final int cantidad;
  final int precioUnitarioCentimos;
  final int subtotalCentimos;
  final int descuentoAsignadoCentimos;
  final int totalCentimos;

  factory DetalleVenta.desde(dynamic json) {
    final mapa = _mapa(json);
    return DetalleVenta(
      id: _texto(mapa['id']),
      productoId: _texto(mapa['producto_id']),
      nombreProducto: _texto(mapa['nombre_producto']),
      codigoProducto: _texto(mapa['codigo_producto']),
      cantidad: _entero(mapa['cantidad'] ?? 0),
      precioUnitarioCentimos: _entero(mapa['precio_unitario_centimos'] ?? 0),
      subtotalCentimos: _entero(mapa['subtotal_centimos'] ?? 0),
      descuentoAsignadoCentimos: _entero(
        mapa['descuento_asignado_centimos'] ?? 0,
      ),
      totalCentimos: _entero(mapa['total_centimos'] ?? 0),
    );
  }
}

class Pago {
  Pago({
    required this.id,
    required this.metodo,
    required this.importeCentimos,
    required this.recibidoCentimos,
    required this.vueltoCentimos,
  });

  final String id;
  final String metodo;
  final int importeCentimos;
  final int? recibidoCentimos;
  final int? vueltoCentimos;

  factory Pago.desde(dynamic json) {
    final mapa = _mapa(json);
    return Pago(
      id: _texto(mapa['id']),
      metodo: _texto(mapa['metodo']),
      importeCentimos: _entero(mapa['importe_centimos'] ?? 0),
      recibidoCentimos: _enteroOpcional(mapa['recibido_centimos']),
      vueltoCentimos: _enteroOpcional(mapa['vuelto_centimos']),
    );
  }
}

class Venta {
  Venta({
    required this.id,
    required this.codigoVenta,
    required this.fecha,
    required this.estado,
    required this.nombreNegocio,
    required this.subtotalCentimos,
    required this.descuentoCentimos,
    required this.totalCentimos,
    required this.detalles,
    required this.pagos,
    required this.sincronizacion,
  });

  final String id;
  final String codigoVenta;
  final DateTime fecha;
  final String estado;
  final String nombreNegocio;
  final int subtotalCentimos;
  final int descuentoCentimos;
  final int totalCentimos;
  final List<DetalleVenta> detalles;
  final List<Pago> pagos;
  final String sincronizacion;

  factory Venta.desde(dynamic json) {
    final mapa = _mapa(json);
    return Venta(
      id: _texto(mapa['id']),
      codigoVenta: _texto(mapa['codigo_venta']),
      fecha: _fecha(mapa['fecha']),
      estado: _texto(mapa['estado']),
      nombreNegocio: _texto(mapa['nombre_negocio']),
      subtotalCentimos: _entero(mapa['subtotal_centimos'] ?? 0),
      descuentoCentimos: _entero(mapa['descuento_centimos'] ?? 0),
      totalCentimos: _entero(mapa['total_centimos'] ?? 0),
      detalles: _lista(mapa['detalles']).map(DetalleVenta.desde).toList(),
      pagos: _lista(mapa['pagos']).map(Pago.desde).toList(),
      sincronizacion: _texto(mapa['sincronizacion']),
    );
  }
}

class Configuracion {
  Configuracion({
    required this.nombreNegocio,
    required this.moneda,
    required this.zonaHoraria,
    required this.version,
  });

  final String nombreNegocio;
  final String moneda;
  final String zonaHoraria;
  final int version;

  factory Configuracion.desde(dynamic json) {
    final mapa = _mapa(json);
    return Configuracion(
      nombreNegocio: _texto(mapa['nombre_negocio']),
      moneda: _texto(mapa['moneda']),
      zonaHoraria: _texto(mapa['zona_horaria']),
      version: _entero(mapa['version'] ?? 1),
    );
  }
}

class DispositivoItem {
  DispositivoItem({
    required this.id,
    required this.nombre,
    required this.tipo,
    required this.activo,
    required this.estadoConexion,
  });

  final String id;
  final String nombre;
  final String tipo;
  final bool activo;
  final String estadoConexion;

  factory DispositivoItem.desde(dynamic json) {
    final mapa = _mapa(json);
    return DispositivoItem(
      id: _texto(mapa['id']),
      nombre: _texto(mapa['nombre']),
      tipo: _texto(mapa['tipo']),
      activo: mapa['activo'] == true,
      estadoConexion: _texto(mapa['estado_conexion']),
    );
  }
}

class KardexItem {
  KardexItem({
    required this.movimientoId,
    required this.operacionId,
    required this.tipoOperacion,
    required this.motivo,
    required this.cantidad,
    required this.stockAnterior,
    required this.stockResultante,
    required this.creadoEn,
  });

  final String movimientoId;
  final String operacionId;
  final String tipoOperacion;
  final String? motivo;
  final int cantidad;
  final int stockAnterior;
  final int stockResultante;
  final DateTime creadoEn;

  factory KardexItem.desde(dynamic json) {
    final mapa = _mapa(json);
    return KardexItem(
      movimientoId: _texto(mapa['movimiento_id']),
      operacionId: _texto(mapa['operacion_id']),
      tipoOperacion: _texto(mapa['tipo_operacion']),
      motivo: _textoOpcional(mapa['motivo']),
      cantidad: _entero(mapa['cantidad']),
      stockAnterior: _entero(mapa['stock_anterior']),
      stockResultante: _entero(mapa['stock_resultante']),
      creadoEn: _fecha(mapa['creado_en']),
    );
  }
}

class TokenVinculacion {
  TokenVinculacion({
    required this.idToken,
    required this.token,
    required this.expiracion,
  });

  final String idToken;
  final String token;
  final DateTime expiracion;

  factory TokenVinculacion.desde(dynamic json) {
    final mapa = _mapa(json);
    return TokenVinculacion(
      idToken: _texto(mapa['id_token']),
      token: _texto(mapa['token']),
      expiracion: _fecha(mapa['expiracion']),
    );
  }
}

class Vinculacion {
  Vinculacion({
    required this.id,
    required this.movilId,
    required this.desktopId,
    required this.fecha,
    required this.revocadoEn,
  });

  final String id;
  final String movilId;
  final String desktopId;
  final DateTime fecha;
  final DateTime? revocadoEn;

  factory Vinculacion.desde(dynamic json) {
    final mapa = _mapa(json);
    return Vinculacion(
      id: _texto(mapa['id']),
      movilId: _texto(mapa['movil_id']),
      desktopId: _texto(mapa['desktop_id']),
      fecha: _fecha(mapa['fecha']),
      revocadoEn: _fechaOpcional(mapa['revocado_en']),
    );
  }
}

class DetalleDevolucion {
  DetalleDevolucion({
    required this.detalleVentaId,
    required this.productoId,
    required this.cantidad,
    required this.reingresaStock,
    required this.importeCentimos,
  });

  final String detalleVentaId;
  final String productoId;
  final int cantidad;
  final bool reingresaStock;
  final int importeCentimos;

  factory DetalleDevolucion.desde(dynamic json) {
    final mapa = _mapa(json);
    return DetalleDevolucion(
      detalleVentaId: _texto(mapa['detalle_venta_id']),
      productoId: _texto(mapa['producto_id']),
      cantidad: _entero(mapa['cantidad'] ?? 0),
      reingresaStock: mapa['reingresa_stock'] == true,
      importeCentimos: _entero(mapa['importe_centimos'] ?? 0),
    );
  }
}

class Devolucion {
  Devolucion({
    required this.id,
    required this.tipo,
    required this.motivo,
    required this.importeTotalCentimos,
    required this.fecha,
    required this.detalles,
  });

  final String id;
  final String tipo;
  final String motivo;
  final int importeTotalCentimos;
  final DateTime fecha;
  final List<DetalleDevolucion> detalles;

  factory Devolucion.desde(dynamic json) {
    final mapa = _mapa(json);
    return Devolucion(
      id: _texto(mapa['id']),
      tipo: _texto(mapa['tipo']),
      motivo: _texto(mapa['motivo']),
      importeTotalCentimos: _entero(mapa['importe_total_centimos'] ?? 0),
      fecha: _fecha(mapa['fecha']),
      detalles: _lista(mapa['detalles']).map(DetalleDevolucion.desde).toList(),
    );
  }
}

class DetalleConteo {
  DetalleConteo({
    required this.productoId,
    required this.stockEsperado,
    required this.cantidadContada,
    required this.versionStock,
    required this.observacion,
  });

  final String productoId;
  final int stockEsperado;
  final int? cantidadContada;
  final int versionStock;
  final String? observacion;

  int? get diferencia =>
      cantidadContada == null ? null : cantidadContada! - stockEsperado;

  factory DetalleConteo.desde(dynamic json) {
    final mapa = _mapa(json);
    return DetalleConteo(
      productoId: _texto(mapa['producto_id']),
      stockEsperado: _entero(mapa['stock_esperado'] ?? 0),
      cantidadContada: _enteroOpcional(mapa['cantidad_contada']),
      versionStock: _entero(mapa['version_stock'] ?? 0),
      observacion: _textoOpcional(mapa['observacion']),
    );
  }
}

class Conteo {
  Conteo({
    required this.id,
    required this.tipo,
    required this.estado,
    required this.iniciadoEn,
    required this.finalizadoEn,
    required this.version,
    required this.detalles,
  });

  final String id;
  final String tipo;
  final String estado;
  final DateTime iniciadoEn;
  final DateTime? finalizadoEn;
  final int version;
  final List<DetalleConteo> detalles;

  bool get abierto => estado == 'EN_CURSO';

  factory Conteo.desde(dynamic json) {
    final mapa = _mapa(json);
    return Conteo(
      id: _texto(mapa['id']),
      tipo: _texto(mapa['tipo']),
      estado: _texto(mapa['estado']),
      iniciadoEn: _fecha(mapa['iniciado_en']),
      finalizadoEn: _fechaOpcional(mapa['finalizado_en']),
      version: _entero(mapa['version'] ?? 1),
      detalles: _lista(mapa['detalles']).map(DetalleConteo.desde).toList(),
    );
  }
}

class EventoAuditoria {
  EventoAuditoria({
    required this.id,
    required this.accion,
    required this.entidad,
    required this.entidadId,
    required this.actorTipo,
    required this.dispositivoId,
    required this.motivo,
    required this.fechaServidor,
    required this.valorAnterior,
    required this.valorNuevo,
  });

  final String id;
  final String accion;
  final String entidad;
  final String? entidadId;
  final String actorTipo;
  final String? dispositivoId;
  final String? motivo;
  final DateTime fechaServidor;
  final Map<String, dynamic>? valorAnterior;
  final Map<String, dynamic>? valorNuevo;

  factory EventoAuditoria.desde(dynamic json) {
    final mapa = _mapa(json);
    Map<String, dynamic>? objeto(dynamic valor) =>
        valor is Map ? valor.cast<String, dynamic>() : null;
    return EventoAuditoria(
      id: _texto(mapa['id']),
      accion: _texto(mapa['accion']),
      entidad: _texto(mapa['entidad']),
      entidadId: _textoOpcional(mapa['entidad_id']),
      actorTipo: _texto(mapa['actor_tipo']),
      dispositivoId: _textoOpcional(mapa['dispositivo_id']),
      motivo: _textoOpcional(mapa['motivo']),
      fechaServidor: _fecha(mapa['fecha_servidor']),
      valorAnterior: objeto(mapa['valor_anterior']),
      valorNuevo: objeto(mapa['valor_nuevo']),
    );
  }
}

class PaginaAuditoria {
  const PaginaAuditoria(this.items, this.siguienteCursor);

  final List<EventoAuditoria> items;
  final String? siguienteCursor;
}
