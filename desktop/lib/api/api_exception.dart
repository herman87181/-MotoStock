/// Error uniforme devuelto por la API de MotoStock.
class ApiException implements Exception {
  ApiException({
    required this.status,
    required this.codigo,
    required this.mensaje,
    this.detalles = const {},
  });

  final int status;
  final String codigo;
  final String mensaje;
  final Map<String, dynamic> detalles;

  bool get esAutoridad =>
      codigo == 'SIN_AUTORIDAD' ||
      codigo == 'CONTROL_VERSION_OBSOLETA' ||
      codigo == 'TRANSFERENCIA_EN_CURSO';

  /// El servidor respondió y rechazó la operación sin aplicarla.
  ///
  /// 401, 408 y 429 no son definitivos: la operación puede reintentarse con
  /// la misma clave. Los 5xx tampoco: el servidor pudo confirmar antes de fallar.
  bool get esRechazoDefinitivo =>
      status >= 400 &&
      status < 500 &&
      status != 401 &&
      status != 408 &&
      status != 429;

  @override
  String toString() => mensaje;

  factory ApiException.desde(int status, dynamic cuerpo) {
    if (cuerpo is Map && cuerpo['error'] is Map) {
      final error = cuerpo['error'] as Map;
      return ApiException(
        status: status,
        codigo: (error['codigo'] ?? 'ERROR').toString(),
        mensaje: (error['mensaje'] ?? 'Ocurrió un error.').toString(),
        detalles:
            (error['detalles'] as Map?)?.cast<String, dynamic>() ?? const {},
      );
    }
    if (cuerpo is Map && cuerpo['detail'] != null) {
      return ApiException(
        status: status,
        codigo: 'VALIDACION',
        mensaje: 'Datos inválidos: ${_resumenValidacion(cuerpo['detail'])}',
      );
    }
    return ApiException(
      status: status,
      codigo: 'ERROR_HTTP',
      mensaje: 'Error del servidor ($status).',
    );
  }

  static String _resumenValidacion(dynamic detalle) {
    if (detalle is List) {
      return detalle
          .map((item) {
            if (item is Map) {
              final campo = (item['loc'] as List?)?.join('.') ?? 'campo';
              return '$campo: ${item['msg']}';
            }
            return item.toString();
          })
          .join('; ');
    }
    return detalle.toString();
  }
}
