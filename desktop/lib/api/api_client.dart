import 'dart:convert';
import 'dart:math';

import 'package:http/http.dart' as http;

import 'api_exception.dart';
import 'models.dart';

/// Genera un UUID v4 sin dependencias externas.
String nuevoUuid() {
  final azar = Random.secure();
  final bytes = List<int>.generate(16, (_) => azar.nextInt(256));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  final hex = bytes
      .map((byte) => byte.toRadixString(16).padLeft(2, '0'))
      .join();
  return '${hex.substring(0, 8)}-${hex.substring(8, 12)}-'
      '${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}';
}

/// Cliente HTTP de la API central. Nunca guarda secretos en disco sin permiso.
class ApiClient {
  ApiClient({required this.baseUrl, http.Client? cliente})
    : _http = cliente ?? http.Client();

  String baseUrl;
  final http.Client _http;
  Duration tiempoMaximo = const Duration(seconds: 30);

  String? accessToken;
  String? refreshToken;
  int controlVersion = 0;

  /// Generación del servidor (ADR-0004); cambia tras restaurar un backup.
  String generacionServidor = '';

  void Function(Sesion sesion)? onSesionRenovada;
  void Function()? onSesionExpirada;

  Uri _uri(String path, [Map<String, dynamic>? query]) {
    final base = Uri.parse('$baseUrl$path');
    if (query == null || query.isEmpty) return base;
    final limpio = <String, String>{};
    query.forEach((clave, valor) {
      if (valor != null && valor.toString().isNotEmpty) {
        limpio[clave] = valor.toString();
      }
    });
    return base.replace(queryParameters: limpio);
  }

  void aplicarSesion(Sesion sesion) {
    accessToken = sesion.accessToken;
    refreshToken = sesion.refreshToken;
    controlVersion = sesion.control.versionControl;
    generacionServidor = sesion.control.generacionServidor;
  }

  void limpiar() {
    accessToken = null;
    refreshToken = null;
    controlVersion = 0;
    generacionServidor = '';
  }

  Future<dynamic> get(
    String path, {
    Map<String, dynamic>? query,
    bool auth = true,
  }) => _peticion('GET', path, query: query, auth: auth);

  Future<dynamic> post(
    String path, {
    Object? body,
    bool comercial = false,
    String? idempotencyKey,
    int? controlVersion,
    String? generacion,
    bool auth = true,
  }) => _peticion(
    'POST',
    path,
    body: body,
    comercial: comercial,
    idempotencyKey: idempotencyKey,
    controlVersion: controlVersion,
    generacion: generacion,
    auth: auth,
  );

  Future<dynamic> patch(
    String path, {
    Object? body,
    bool comercial = false,
    String? idempotencyKey,
  }) => _peticion(
    'PATCH',
    path,
    body: body,
    comercial: comercial,
    idempotencyKey: idempotencyKey,
  );

  Future<http.Response> descargar(String path) async {
    await _asegurarToken();
    var respuesta = await _http.get(
      _uri(path),
      headers: _cabeceras(auth: true),
    );
    if (respuesta.statusCode == 401 && await _refrescar()) {
      respuesta = await _http.get(_uri(path), headers: _cabeceras(auth: true));
    }
    if (respuesta.statusCode >= 400) {
      throw ApiException.desde(
        respuesta.statusCode,
        _decodificar(respuesta.body),
      );
    }
    return respuesta;
  }

  Future<http.Response> descargarPost(String path, {Object? body}) async {
    await _asegurarToken();
    Future<http.Response> enviar() => _http.post(
      _uri(path),
      headers: {..._cabeceras(auth: true), 'Content-Type': 'application/json'},
      body: jsonEncode(body ?? const <String, dynamic>{}),
    );
    var respuesta = await enviar();
    if (respuesta.statusCode == 401 && await _refrescar()) {
      respuesta = await enviar();
    }
    if (respuesta.statusCode >= 400) {
      throw ApiException.desde(
        respuesta.statusCode,
        _decodificar(respuesta.body),
      );
    }
    return respuesta;
  }

  Future<void> _asegurarToken() async {
    if (accessToken == null) {
      throw ApiException(
        status: 401,
        codigo: 'NO_AUTENTICADO',
        mensaje: 'Inicia sesión para continuar.',
      );
    }
  }

  Map<String, String> _cabeceras({
    required bool auth,
    bool comercial = false,
    String? idempotencyKey,
    int? controlVersion,
    String? generacion,
  }) {
    final cabeceras = <String, String>{'Accept': 'application/json'};
    if (auth && accessToken != null) {
      cabeceras['Authorization'] = 'Bearer $accessToken';
    }
    if (comercial) {
      cabeceras['Idempotency-Key'] = idempotencyKey ?? nuevoUuid();
      cabeceras['X-Control-Version'] =
          '${controlVersion ?? this.controlVersion}';
      cabeceras['X-Generacion-Servidor'] = generacion ?? generacionServidor;
    }
    return cabeceras;
  }

  Future<dynamic> _peticion(
    String metodo,
    String path, {
    Object? body,
    Map<String, dynamic>? query,
    bool comercial = false,
    String? idempotencyKey,
    int? controlVersion,
    String? generacion,
    bool auth = true,
  }) async {
    if (auth) await _asegurarToken();
    final clave = idempotencyKey ?? nuevoUuid();
    var respuesta = await _enviar(
      metodo,
      path,
      body: body,
      query: query,
      comercial: comercial,
      idempotencyKey: clave,
      controlVersion: controlVersion,
      generacion: generacion,
      auth: auth,
    );

    if (respuesta.statusCode == 401 && auth && await _refrescar()) {
      respuesta = await _enviar(
        metodo,
        path,
        body: body,
        query: query,
        comercial: comercial,
        idempotencyKey: clave,
        controlVersion: controlVersion,
        generacion: generacion,
        auth: auth,
      );
    }

    if (respuesta.statusCode >= 400) {
      throw ApiException.desde(
        respuesta.statusCode,
        _decodificar(respuesta.body),
      );
    }
    if (respuesta.statusCode == 204 || respuesta.body.isEmpty) return null;
    return _decodificar(respuesta.body);
  }

  Future<http.Response> _enviar(
    String metodo,
    String path, {
    Object? body,
    Map<String, dynamic>? query,
    required bool comercial,
    required String idempotencyKey,
    int? controlVersion,
    String? generacion,
    required bool auth,
  }) async {
    final cabeceras = _cabeceras(
      auth: auth,
      comercial: comercial,
      idempotencyKey: idempotencyKey,
      controlVersion: controlVersion,
      generacion: generacion,
    );
    final uri = _uri(path, query);
    final Future<http.Response> envio;
    switch (metodo) {
      case 'GET':
        envio = _http.get(uri, headers: cabeceras);
      case 'POST':
        if (body == null) {
          envio = _http.post(uri, headers: cabeceras);
        } else {
          cabeceras['Content-Type'] = 'application/json';
          envio = _http.post(uri, headers: cabeceras, body: jsonEncode(body));
        }
      case 'PATCH':
        cabeceras['Content-Type'] = 'application/json';
        envio = _http.patch(uri, headers: cabeceras, body: jsonEncode(body));
      default:
        throw UnsupportedError('Método no soportado: $metodo');
    }
    // Un tiempo agotado no significa rechazo: el servidor pudo haber confirmado.
    return envio.timeout(tiempoMaximo);
  }

  Future<bool>? _refrescoEnCurso;

  /// Renueva el access token (p. ej. tras un cierre 4401 del WebSocket).
  Future<bool> renovarSesion() => _refrescar();

  /// Una sola renovación a la vez: el servidor trata dos renovaciones
  /// simultáneas del mismo token como reutilización y revoca la sesión.
  Future<bool> _refrescar() {
    final enCurso = _refrescoEnCurso;
    if (enCurso != null) return enCurso;
    final nuevo = _renovarToken().whenComplete(() => _refrescoEnCurso = null);
    _refrescoEnCurso = nuevo;
    return nuevo;
  }

  Future<bool> _renovarToken() async {
    final token = refreshToken;
    if (token == null) return false;
    try {
      final respuesta = await _http.post(
        _uri('/auth/refresh'),
        headers: {
          'Content-Type': 'application/json',
          'Accept': 'application/json',
        },
        body: jsonEncode({'refresh_token': token}),
      );
      if (respuesta.statusCode != 200) {
        limpiar();
        onSesionExpirada?.call();
        return false;
      }
      final sesion = Sesion.desde(_decodificar(respuesta.body));
      aplicarSesion(sesion);
      onSesionRenovada?.call(sesion);
      return true;
    } catch (_) {
      limpiar();
      onSesionExpirada?.call();
      return false;
    }
  }

  dynamic _decodificar(String cuerpo) {
    if (cuerpo.isEmpty) return null;
    try {
      return jsonDecode(cuerpo);
    } catch (_) {
      return cuerpo;
    }
  }
}
