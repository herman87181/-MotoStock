import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:flutter_test/flutter_test.dart';
import 'package:motostock_desktop/api/tiempo_real.dart';
import 'package:motostock_desktop/state/lector_remoto.dart';

/// Servidor WebSocket local real (sin mocks) que registra lo recibido.
class ServidorPrueba {
  late HttpServer _http;
  final conexiones = StreamController<WebSocket>.broadcast();
  final recibidos = <Map<String, dynamic>>[];
  final _recibido = StreamController<Map<String, dynamic>>.broadcast();
  final cabecerasAuth = <String?>[];
  WebSocket? actual;

  String get base => 'http://127.0.0.1:${_http.port}/api/v1';

  Future<void> iniciar() async {
    _http = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    _http.listen((peticion) async {
      cabecerasAuth.add(peticion.headers.value('authorization'));
      final socket = await WebSocketTransformer.upgrade(peticion);
      actual = socket;
      conexiones.add(socket);
      socket.listen((crudo) {
        final json = jsonDecode(crudo as String) as Map<String, dynamic>;
        recibidos.add(json);
        _recibido.add(json);
      });
    });
  }

  Future<Map<String, dynamic>> esperar(String evento) => _recibido.stream
      .firstWhere((m) => m['evento'] == evento)
      .timeout(const Duration(seconds: 5));

  void enviar(
    String evento,
    Map<String, dynamic> datos, {
    String? sesionId,
    String? id,
  }) {
    actual!.add(
      jsonEncode({
        'version': 1,
        'evento': evento,
        'id_evento': id ?? 'srv-${DateTime.now().microsecondsSinceEpoch}',
        'sesion_id': ?sesionId,
        'datos': datos,
      }),
    );
  }

  Future<void> cerrar() => _http.close(force: true);
}

TiempoReal crearCanal(
  ServidorPrueba servidor, {
  Future<bool> Function()? renovar,
}) => TiempoReal(
  baseUrl: () => servidor.base,
  token: () => 'token-prueba',
  renovarToken: renovar,
  intervaloPing: const Duration(milliseconds: 100),
  esperaMaxima: const Duration(milliseconds: 200),
  azar: Random(1),
);

void main() {
  test('la URL del WebSocket deriva de la base REST', () {
    expect(
      TiempoReal.urlWebSocket('http://127.0.0.1:8000/api/v1'),
      'ws://127.0.0.1:8000/api/v1/ws',
    );
    expect(
      TiempoReal.urlWebSocket('https://motostock.example/api/v1/'),
      'wss://motostock.example/api/v1/ws',
    );
  });

  test('el backoff crece, tiene jitter y respeta el máximo', () {
    final canal = TiempoReal(
      baseUrl: () => 'http://x/api/v1',
      token: () => null,
      azar: Random(7),
    );
    for (var intento = 0; intento < 12; intento++) {
      final espera = canal.siguienteEspera(intento).inMilliseconds;
      final base = min(30000, 1000 * pow(2, min(intento, 10)).toInt());
      expect(espera, inInclusiveRange(base ~/ 2, base));
    }
  });

  group('con servidor local', () {
    late ServidorPrueba servidor;

    setUp(() async {
      servidor = ServidorPrueba();
      await servidor.iniciar();
    });

    tearDown(() => servidor.cerrar());

    test('envía Bearer en cabecera, hace ping y entrega eventos', () async {
      final canal = crearCanal(servidor);
      final recibido = canal.eventos.first;
      canal.iniciar();
      await servidor.conexiones.stream.first;
      expect(servidor.cabecerasAuth.single, 'Bearer token-prueba');
      await servidor.esperar('ping');
      servidor.enviar('products.updated', {
        'producto_ids': ['p1'],
        'cursor': 3,
      });
      final evento = await recibido.timeout(const Duration(seconds: 5));
      expect(evento.evento, 'products.updated');
      expect(evento.datos['cursor'], 3);
      await canal.cerrar();
    });

    test(
      'reconecta tras un cierre inesperado',
      () async {
        final canal = crearCanal(servidor);
        final conexiones = <WebSocket>[];
        final sub = servidor.conexiones.stream.listen(conexiones.add);
        final primeraConexion = servidor.conexiones.stream.first;
        canal.iniciar();
        await primeraConexion;
        await canal.cambiosConexion.firstWhere((c) => c);
        final desconectado = canal.cambiosConexion.firstWhere((c) => !c);
        final reconectado = canal.cambiosConexion
            .skip(1)
            .firstWhere((c) => c)
            .timeout(const Duration(seconds: 5));
        unawaited(servidor.actual!.close(1011));
        await desconectado.timeout(const Duration(seconds: 5));
        await reconectado;
        expect(conexiones.length, 2);
        await sub.cancel();
        await canal.cerrar();
      },
      skip: Platform.isWindows
          ? 'Cierre de loopback inestable en Windows'
          : false,
    );

    test('4001 termina la sesión sin reconectar', () async {
      final canal = crearCanal(servidor);
      final terminada = Completer<void>();
      canal.alTerminarSesion = terminada.complete;
      canal.iniciar();
      await servidor.conexiones.stream.first;
      await servidor.actual!.close(cierreSesionRevocada);
      await terminada.future.timeout(const Duration(seconds: 5));
      await Future<void>.delayed(const Duration(milliseconds: 400));
      expect(servidor.cabecerasAuth.length, 1);
      await canal.cerrar();
    });

    test(
      '4000 (otra instancia) deja de reconectar',
      () async {
        final canal = crearCanal(servidor);
        final primeraConexion = servidor.conexiones.stream.first;
        canal.iniciar();
        await primeraConexion;
        await canal.cambiosConexion.firstWhere((c) => c);
        final desconectado = canal.cambiosConexion.firstWhere((c) => !c);
        unawaited(servidor.actual!.close(cierreReemplazada));
        await desconectado.timeout(const Duration(seconds: 5));
        await Future<void>.delayed(const Duration(milliseconds: 400));
        expect(servidor.cabecerasAuth.length, 1);
        expect(canal.reemplazada, isTrue);
        await canal.cerrar();
      },
      skip: Platform.isWindows
          ? 'Cierre de loopback inestable en Windows'
          : false,
    );

    test('4401 renueva el token y vuelve a conectar', () async {
      var renovaciones = 0;
      final canal = crearCanal(
        servidor,
        renovar: () async {
          renovaciones += 1;
          return true;
        },
      );
      canal.iniciar();
      await servidor.conexiones.stream.first;
      await servidor.actual!.close(cierreNoAutenticado);
      await servidor.conexiones.stream.first.timeout(
        const Duration(seconds: 5),
      );
      expect(renovaciones, 1);
      await canal.cerrar();
    });

    test('lector remoto: deduplica lecturas y reanuda el mismo carrito', () async {
      final canal = crearCanal(servidor);
      final leidos = <String>[];
      final lector = LectorRemoto(
        canal: canal,
        resolver: (codigo, formato) async {
          leidos.add(codigo);
          return ResultadoLectura('ACEPTADO', productoId: 'prod-$codigo');
        },
      );
      canal.iniciar();
      await canal.cambiosConexion.firstWhere((c) => c);

      expect(lector.iniciar('carrito-1'), isTrue);
      final inicio = await servidor.esperar('scanner.start');
      expect(inicio['datos'], {
        'operacion_cliente_id': 'carrito-1',
        'contexto': 'VENTA',
      });
      expect(inicio.containsKey('sesion_id'), isFalse);

      servidor.enviar('scanner.started', {
        'operacion_cliente_id': 'carrito-1',
        'vence_en': '2026-12-07T12:00:00Z',
      }, sesionId: 'ses-1');
      servidor.enviar('scanner.ready', {}, sesionId: 'ses-1');
      await lector.cambios.firstWhere(
        (_) => lector.estado == EstadoLector.activo,
      );

      servidor.enviar(
        'scanner.barcode',
        {'codigo': 'A1', 'formato': 'CODE_128'},
        sesionId: 'ses-1',
        id: 'lectura-1',
      );
      final ack = await servidor.esperar('scanner.ack');
      expect(ack['datos'], {
        'id_evento_escaneo': 'lectura-1',
        'resultado': 'ACEPTADO',
        'producto_id': 'prod-A1',
      });

      // El mismo ID otra vez (ACK perdido): mismo ACK, sin agregar otra unidad.
      servidor.enviar(
        'scanner.barcode',
        {'codigo': 'A1', 'formato': 'CODE_128'},
        sesionId: 'ses-1',
        id: 'lectura-1',
      );
      await servidor.esperar('scanner.ack');
      expect(leidos, ['A1']);

      // Lecturas de otra sesión se ignoran.
      servidor.enviar(
        'scanner.barcode',
        {'codigo': 'B2', 'formato': 'CODE_128'},
        sesionId: 'otra',
        id: 'lectura-2',
      );

      // Se cae la conexión: pausa; al volver, reanuda la misma sesión y carrito.
      // Suscribirse antes del cierre evita perder eventos por ser broadcast.
      final pausa = lector.cambios.firstWhere(
        (_) => lector.estado == EstadoLector.pausado,
      );
      final reanudacionPendiente = servidor.esperar('scanner.start');
      await servidor.actual!.close(1011);
      await pausa;
      final reanudacion = await reanudacionPendiente;
      expect(reanudacion['sesion_id'], 'ses-1');
      expect(reanudacion['datos']['operacion_cliente_id'], 'carrito-1');
      expect(leidos, ['A1']);

      // Carrito nuevo: se detiene la sesión y no se reutiliza.
      lector.olvidarCarrito();
      final parada = await servidor.esperar('scanner.stop');
      expect(parada['sesion_id'], 'ses-1');
      lector.iniciar('carrito-2');
      final nueva = await servidor.esperar('scanner.start');
      expect(nueva.containsKey('sesion_id'), isFalse);

      await lector.cerrar();
      await canal.cerrar();
    });
  });
}
