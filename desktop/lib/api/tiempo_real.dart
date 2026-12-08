import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'api_client.dart';

/// Mensaje recibido por WebSocket (sobre de docs/06).
class EventoTiempoReal {
  const EventoTiempoReal({
    required this.evento,
    required this.idEvento,
    required this.datos,
    this.sesionId,
  });

  final String evento;
  final String idEvento;
  final String? sesionId;
  final Map<String, dynamic> datos;

  static EventoTiempoReal? desde(Object? crudo) {
    if (crudo is! String) return null;
    try {
      final json = jsonDecode(crudo);
      if (json is! Map<String, dynamic> || json['version'] != 1) return null;
      final datos = json['datos'];
      return EventoTiempoReal(
        evento: json['evento'].toString(),
        idEvento: json['id_evento'].toString(),
        sesionId: json['sesion_id']?.toString(),
        datos: datos is Map<String, dynamic> ? datos : const {},
      );
    } catch (_) {
      return null;
    }
  }
}

typedef ConectorWebSocket = Future<WebSocket> Function(
  String url,
  Map<String, dynamic> cabeceras,
);

Future<WebSocket> _conectarPorDefecto(
  String url,
  Map<String, dynamic> cabeceras,
) => WebSocket.connect(url, headers: cabeceras);

/// Códigos de cierre de ADR-0007.
const cierreReemplazada = 4000;
const cierreSesionRevocada = 4001;
const cierreNoAutenticado = 4401;
const cierrePasswordTemporal = 4403;

/// Conexión WebSocket con heartbeat y reconexión con backoff y jitter (ADR-0007).
///
/// No es fuente de verdad: ante cualquier pérdida el estado se recupera por REST.
/// El token va en la cabecera Authorization, nunca en la URL.
class TiempoReal {
  TiempoReal({
    required this.baseUrl,
    required this.token,
    this.renovarToken,
    ConectorWebSocket? conectar,
    this.intervaloPing = const Duration(seconds: 25),
    this.esperaMaxima = const Duration(seconds: 30),
    Random? azar,
  }) : _conectar = conectar ?? _conectarPorDefecto,
       _azar = azar ?? Random();

  /// URL REST base, p. ej. `http://127.0.0.1:8000/api/v1`.
  final String Function() baseUrl;
  final String? Function() token;

  /// Renueva el access token tras un cierre 4401; false si la sesión terminó.
  final Future<bool> Function()? renovarToken;
  final ConectorWebSocket _conectar;
  final Duration intervaloPing;
  final Duration esperaMaxima;
  final Random _azar;

  final _eventos = StreamController<EventoTiempoReal>.broadcast();
  final _conexion = StreamController<bool>.broadcast();
  WebSocket? _socket;
  Timer? _ping;
  Timer? _reintento;
  bool _activo = false;
  bool _conectado = false;
  int _intentos = 0;

  Stream<EventoTiempoReal> get eventos => _eventos.stream;

  /// Emite true al conectar y false al perder la conexión.
  Stream<bool> get cambiosConexion => _conexion.stream;
  bool get conectado => _conectado;

  /// El servidor cerró con 4000: este dispositivo se conectó en otra ventana.
  bool reemplazada = false;

  /// Callback opcional al terminar la sesión (revocada o sin renovación posible).
  void Function()? alTerminarSesion;

  static String urlWebSocket(String base) {
    final uri = Uri.parse(base.replaceAll(RegExp(r'/$'), ''));
    final esquema = uri.scheme == 'https' ? 'wss' : 'ws';
    return uri.replace(scheme: esquema, path: '${uri.path}/ws').toString();
  }

  void iniciar() {
    if (_activo) return;
    _activo = true;
    reemplazada = false;
    _intentos = 0;
    _abrir();
  }

  Future<void> detener() async {
    _activo = false;
    _reintento?.cancel();
    _ping?.cancel();
    final socket = _socket;
    _socket = null;
    _marcar(false);
    await socket?.close(1000);
  }

  Future<void> cerrar() async {
    await detener();
    await _eventos.close();
    await _conexion.close();
  }

  /// Envía un evento; devuelve false si no hay conexión (no se encola).
  bool enviar(
    String evento,
    Map<String, dynamic> datos, {
    String? sesionId,
    String? idEvento,
  }) {
    final socket = _socket;
    if (socket == null || !_conectado) return false;
    socket.add(
      jsonEncode({
        'version': 1,
        'evento': evento,
        'id_evento': idEvento ?? nuevoUuid(),
        'sesion_id': ?sesionId,
        'datos': datos,
      }),
    );
    return true;
  }

  Future<void> _abrir() async {
    final acceso = token();
    if (!_activo || acceso == null) return;
    try {
      final socket = await _conectar(urlWebSocket(baseUrl()), {
        'Authorization': 'Bearer $acceso',
      });
      if (!_activo) {
        await socket.close(1000);
        return;
      }
      _socket = socket;
      _intentos = 0;
      _marcar(true);
      _ping = Timer.periodic(intervaloPing, (_) => enviar('ping', const {}));
      socket.listen(
        (crudo) {
          final evento = EventoTiempoReal.desde(crudo);
          if (evento != null && evento.evento != 'pong') _eventos.add(evento);
        },
        onDone: () => _alCerrar(socket.closeCode),
        onError: (_) => _alCerrar(null),
        cancelOnError: true,
      );
    } catch (_) {
      // Red caída o servidor no disponible. El rechazo de autenticación no llega
      // aquí: el servidor acepta y cierra con 4401/4403 (ADR-0007).
      _programarReintento();
    }
  }

  Future<void> _alCerrar(int? codigo) async {
    _ping?.cancel();
    _socket = null;
    _marcar(false);
    if (!_activo) return;
    if (codigo == cierreReemplazada) {
      // Otra instancia de este dispositivo tomó el canal: reconectar haría que
      // ambas se expulsen sin fin. Se reanuda al volver a iniciar sesión.
      _activo = false;
      reemplazada = true;
      return;
    }
    if (codigo == cierreSesionRevocada || codigo == cierrePasswordTemporal) {
      _activo = false;
      alTerminarSesion?.call();
      return;
    }
    if (codigo == cierreNoAutenticado) {
      final renovado = await (renovarToken?.call() ?? Future.value(false));
      if (!renovado) {
        _activo = false;
        alTerminarSesion?.call();
        return;
      }
    }
    _programarReintento();
  }

  void _programarReintento() {
    if (!_activo) return;
    _reintento?.cancel();
    _reintento = Timer(siguienteEspera(_intentos), _abrir);
    _intentos += 1;
  }

  /// Backoff exponencial 1 s → máximo, con jitter entre 50 % y 100 %.
  Duration siguienteEspera(int intento) {
    final base = min(
      esperaMaxima.inMilliseconds,
      1000 * pow(2, min(intento, 10)).toInt(),
    );
    final conJitter = base ~/ 2 + _azar.nextInt(base ~/ 2 + 1);
    return Duration(milliseconds: conJitter);
  }

  void _marcar(bool valor) {
    if (_conectado == valor) return;
    _conectado = valor;
    if (!_conexion.isClosed) _conexion.add(valor);
  }
}
