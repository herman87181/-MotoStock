import 'dart:async';

import '../api/api_client.dart';
import '../api/tiempo_real.dart';

/// Estados del lector remoto vistos desde la PC.
enum EstadoLector {
  inactivo,
  solicitando,
  esperandoMovil,
  activo,
  pausado,
  ocupado,
}

/// Resultado de una lectura, enviado al móvil como `scanner.ack`.
class ResultadoLectura {
  const ResultadoLectura(this.resultado, {this.productoId, this.mensaje});

  /// ACEPTADO, DESCONOCIDO, INACTIVO, STOCK_INSUFICIENTE o ERROR.
  final String resultado;
  final String? productoId;
  final String? mensaje;

  Map<String, dynamic> datos(String idEventoEscaneo) => {
    'id_evento_escaneo': idEventoEscaneo,
    'resultado': resultado,
    'producto_id': ?productoId,
    'mensaje': ?mensaje,
  };
}

/// Decide qué hacer con un código leído (p. ej. agregarlo al carrito).
typedef ResolverLectura = Future<ResultadoLectura> Function(
  String codigo,
  String formato,
);

/// Sesión de escáner remoto del lado de la PC (docs/06).
///
/// - Una sesión por carrito local (`operacion_cliente_id`); un carrito nuevo abre
///   una sesión nueva y nunca reutiliza lecturas viejas.
/// - Deduplica por `id_evento`: una lectura repetida reenvía el ACK previo y no
///   agrega otra unidad.
/// - Tras reconectar, reanuda la misma sesión solo si el carrito sigue siendo el
///   mismo (la PC confirma así el carrito recuperado).
/// - No vende ni ajusta stock: solo entrega códigos a [resolver].
class LectorRemoto {
  LectorRemoto({required this.canal, required this.resolver}) {
    _eventos = canal.eventos.listen(_manejar);
    _conexion = canal.cambiosConexion.listen(_alCambiarConexion);
  }

  final TiempoReal canal;
  final ResolverLectura resolver;
  late final StreamSubscription<EventoTiempoReal> _eventos;
  late final StreamSubscription<bool> _conexion;

  final _cambios = StreamController<void>.broadcast();
  final Map<String, ResultadoLectura> _procesadas = {};
  final Set<String> _enCurso = {};

  EstadoLector estado = EstadoLector.inactivo;
  String? sesionId;
  String? carritoId;
  String contexto = 'VENTA';
  String? mensaje;
  DateTime? venceEn;

  Stream<void> get cambios => _cambios.stream;
  bool get abierto => estado != EstadoLector.inactivo;

  /// Solicita el lector para [carrito]. Si ya hay sesión del mismo carrito, la
  /// reanuda; si el carrito es otro, el servidor cierra la anterior.
  bool iniciar(String carrito, {String contexto = 'VENTA'}) {
    final reanudar = carrito == carritoId ? sesionId : null;
    if (carrito != carritoId) _procesadas.clear();
    carritoId = carrito;
    this.contexto = contexto;
    final enviado = canal.enviar('scanner.start', {
      'operacion_cliente_id': carrito,
      'contexto': contexto,
    }, sesionId: reanudar);
    if (!enviado) {
      _cambiar(
        EstadoLector.inactivo,
        'Sin conexión en tiempo real con el servidor.',
      );
      return false;
    }
    _cambiar(EstadoLector.solicitando, 'Solicitando el lector del móvil…');
    return true;
  }

  /// Cierra la sesión (antes de confirmar la venta o al cancelar).
  void detener([String motivo = 'CANCELADA_EN_PC']) {
    final actual = sesionId;
    if (actual != null) {
      canal.enviar('scanner.stop', {'motivo': motivo}, sesionId: actual);
    }
    _cerrarLocal(null);
  }

  /// El carrito se vació o se confirmó: las lecturas viejas no pasan al nuevo.
  void olvidarCarrito() {
    if (abierto) detener('CARRITO_NUEVO');
    carritoId = null;
    _procesadas.clear();
  }

  Future<void> cerrar() async {
    await _eventos.cancel();
    await _conexion.cancel();
    await _cambios.close();
  }

  void _alCambiarConexion(bool conectado) {
    if (!conectado) {
      if (sesionId != null) {
        _cambiar(EstadoLector.pausado, 'Conexión perdida: lector en pausa.');
      }
      return;
    }
    final carrito = carritoId;
    if (estado == EstadoLector.pausado && carrito != null) {
      iniciar(carrito, contexto: contexto);
    }
  }

  Future<void> _manejar(EventoTiempoReal evento) async {
    switch (evento.evento) {
      case 'scanner.started':
        if (evento.datos['operacion_cliente_id'] != carritoId) return;
        sesionId = evento.sesionId;
        venceEn = DateTime.tryParse('${evento.datos['vence_en']}');
        _cambiar(EstadoLector.esperandoMovil, 'Esperando que el móvil acepte…');
      case 'scanner.ready':
        if (!_esMia(evento)) return;
        _cambiar(EstadoLector.activo, 'Lector remoto activo.');
      case 'scanner.busy':
        if (!_esMia(evento)) return;
        _cerrarLocal('El móvil está ocupado (${evento.datos['motivo']}).');
      case 'scanner.stopped':
        if (!_esMia(evento)) return;
        _cerrarLocal(_motivoParada('${evento.datos['motivo']}'));
      case 'scanner.barcode':
        if (!_esMia(evento)) return;
        await _leer(evento);
      case 'error':
        final codigo = '${evento.datos['codigo']}';
        if (codigo == 'DESTINO_NO_CONECTADO' && abierto) {
          mensaje = 'El móvil no está conectado. Ábrelo en modo lector.';
          _cambios.add(null);
        } else if (estado == EstadoLector.solicitando) {
          _cerrarLocal('${evento.datos['mensaje']}');
        }
    }
  }

  bool _esMia(EventoTiempoReal evento) =>
      sesionId != null && evento.sesionId == sesionId;

  Future<void> _leer(EventoTiempoReal evento) async {
    final id = evento.idEvento;
    final previa = _procesadas[id];
    if (previa != null) {
      canal.enviar('scanner.ack', previa.datos(id), sesionId: sesionId);
      return;
    }
    if (!_enCurso.add(id)) return; // reintento mientras se procesa
    ResultadoLectura resultado;
    try {
      resultado = await resolver(
        '${evento.datos['codigo']}',
        '${evento.datos['formato']}',
      );
    } catch (_) {
      resultado = const ResultadoLectura(
        'ERROR',
        mensaje: 'No se pudo procesar la lectura.',
      );
    } finally {
      _enCurso.remove(id);
    }
    _procesadas[id] = resultado;
    canal.enviar('scanner.ack', resultado.datos(id), sesionId: sesionId);
  }

  String _motivoParada(String motivo) => switch (motivo) {
    'VENCIDA' => 'La sesión del lector venció.',
    'REEMPLAZADA' => 'Se abrió otra sesión de lector.',
    'VINCULO_REVOCADO' => 'Se revocó el vínculo con el móvil.',
    _ => 'Lector remoto detenido.',
  };

  void _cerrarLocal(String? aviso) {
    sesionId = null;
    venceEn = null;
    _cambiar(EstadoLector.inactivo, aviso);
  }

  void _cambiar(EstadoLector nuevo, String? aviso) {
    estado = nuevo;
    mensaje = aviso;
    if (!_cambios.isClosed) _cambios.add(null);
  }
}

/// Identificador de carrito nuevo (UUID v4).
String nuevoCarrito() => nuevoUuid();
