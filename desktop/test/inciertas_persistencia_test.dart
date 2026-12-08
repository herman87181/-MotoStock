import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:motostock_desktop/api/api_client.dart';
import 'package:motostock_desktop/api/servicio.dart';
import 'package:motostock_desktop/state/almacen.dart';

/// F9-06: una alta comercial incierta conserva clave e ID tras reiniciar la app,
/// siempre que se reintente el mismo contenido (RN-67).
void main() {
  late Directory directorio;
  late List<http.Request> peticiones;
  late List<Object> respuestas;

  setUp(() async {
    directorio = await Directory.systemTemp.createTemp('motostock_inciertas_');
    peticiones = [];
    respuestas = [];
  });

  tearDown(() async {
    if (await directorio.exists()) await directorio.delete(recursive: true);
  });

  Almacen almacen() => Almacen(
    nombreArchivo: 'operaciones_inciertas.json',
    directorio: () async => directorio,
  );

  Servicio crear() {
    final cliente = MockClient((peticion) async {
      peticiones.add(peticion);
      final siguiente = respuestas.removeAt(0);
      if (siguiente is Exception) throw siguiente;
      return siguiente as http.Response;
    });
    final api = ApiClient(baseUrl: 'http://local/api/v1', cliente: cliente)
      ..accessToken = 'token-de-prueba'
      ..controlVersion = 3
      ..generacionServidor = 'g1';
    return Servicio(api, almacenInciertas: almacen());
  }

  String clave(http.Request p) => p.headers['Idempotency-Key']!;
  String id(http.Request p) => (jsonDecode(p.body) as Map)['id'] as String;

  test(
    'una respuesta perdida se reintenta con la misma clave tras reiniciar',
    () async {
      final primera = crear();
      respuestas.add(http.ClientException('conexión cortada'));
      await expectLater(
        primera.registrarEntrada(productoId: 'p1', cantidad: 3),
        throwsA(isA<http.ClientException>()),
      );

      // "Reinicio": instancia nueva y cliente HTTP nuevo, mismo disco.
      final reiniciada = crear();
      respuestas.add(http.Response('{}', 201));
      await reiniciada.registrarEntrada(productoId: 'p1', cantidad: 3);

      expect(clave(peticiones[1]), clave(peticiones[0]));
      expect(id(peticiones[1]), id(peticiones[0]));

      // Al confirmarse, el registro desaparece del disco.
      final guardado = jsonDecode(
        await File('${directorio.path}/motostock/operaciones_inciertas.json')
            .readAsString(),
      );
      expect(guardado['operaciones'], isEmpty);
    },
  );

  test('contenido distinto tras reiniciar usa una clave nueva', () async {
    final primera = crear();
    respuestas.add(http.ClientException('conexión cortada'));
    await expectLater(
      primera.registrarEntrada(productoId: 'p1', cantidad: 3),
      throwsA(isA<http.ClientException>()),
    );

    final reiniciada = crear();
    respuestas.add(http.Response('{}', 201));
    await reiniciada.registrarEntrada(productoId: 'p1', cantidad: 4);

    expect(clave(peticiones[1]), isNot(clave(peticiones[0])));
    expect(id(peticiones[1]), isNot(id(peticiones[0])));
  });

  test('un registro vencido no se reutiliza', () async {
    final archivo = File(
      '${directorio.path}/motostock/operaciones_inciertas.json',
    );
    await archivo.parent.create(recursive: true);
    await archivo.writeAsString(
      jsonEncode({
        'operaciones': [
          {
            'huella': 'x',
            'clave': 'clave-vieja',
            'id': 'id-viejo',
            'guardada_en': DateTime.now()
                .toUtc()
                .subtract(const Duration(days: 30))
                .toIso8601String(),
          },
        ],
      }),
    );

    final servicio = crear();
    respuestas.add(http.Response('{}', 201));
    await servicio.registrarEntrada(productoId: 'p1', cantidad: 3);
    expect(clave(peticiones.single), isNot('clave-vieja'));
  });

  test(
    'un rechazo definitivo borra el registro para no reutilizarlo',
    () async {
      final primera = crear();
      respuestas.add(
        http.Response(
          jsonEncode({
            'error': {'codigo': 'INVALIDO', 'mensaje': 'x', 'detalles': {}},
          }),
          422,
        ),
      );
      await expectLater(
        primera.registrarEntrada(productoId: 'p1', cantidad: 3),
        throwsA(anything),
      );

      final reiniciada = crear();
      respuestas.add(http.Response('{}', 201));
      await reiniciada.registrarEntrada(productoId: 'p1', cantidad: 3);
      expect(clave(peticiones[1]), isNot(clave(peticiones[0])));
    },
  );
}
