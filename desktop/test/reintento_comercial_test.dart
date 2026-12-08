import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:motostock_desktop/api/api_client.dart';
import 'package:motostock_desktop/api/api_exception.dart';
import 'package:motostock_desktop/api/servicio.dart';

/// Altas comerciales con respuesta perdida (RN-67): reintentar el mismo
/// contenido reutiliza Idempotency-Key e ID; un rechazo definitivo no.
void main() {
  late List<http.Request> peticiones;
  late List<Object> respuestas;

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
    return Servicio(api);
  }

  String clave(http.Request p) => p.headers['Idempotency-Key']!;
  String id(http.Request p) => (jsonDecode(p.body) as Map)['id'] as String;

  setUp(() {
    peticiones = [];
    respuestas = [];
  });

  test('respuesta perdida: el reintento usa la misma clave e ID', () async {
    final servicio = crear();
    respuestas
      ..add(http.ClientException('conexión cortada'))
      ..add(http.Response('{}', 201))
      ..add(http.Response('{}', 201));

    await expectLater(
      servicio.registrarEntrada(productoId: 'p1', cantidad: 4),
      throwsA(isA<http.ClientException>()),
    );
    await servicio.registrarEntrada(productoId: 'p1', cantidad: 4);
    expect(clave(peticiones[1]), clave(peticiones[0]));
    expect(id(peticiones[1]), id(peticiones[0]));

    // Tras el éxito, la misma entrada es una operación nueva.
    await servicio.registrarEntrada(productoId: 'p1', cantidad: 4);
    expect(clave(peticiones[2]), isNot(clave(peticiones[0])));
    expect(id(peticiones[2]), isNot(id(peticiones[0])));
  });

  test('5xx es incierto; contenido distinto usa IDs nuevos', () async {
    final servicio = crear();
    final error503 = jsonEncode({
      'error': {'codigo': 'NO_DISPONIBLE', 'mensaje': 'x', 'detalles': {}},
    });
    respuestas
      ..add(http.Response(error503, 503))
      ..add(http.Response('{}', 201))
      ..add(http.Response('{}', 201));

    await expectLater(
      servicio.registrarEntrada(productoId: 'p1', cantidad: 4),
      throwsA(isA<ApiException>()),
    );
    await servicio.registrarEntrada(productoId: 'p1', cantidad: 5);
    expect(clave(peticiones[1]), isNot(clave(peticiones[0])));
    await servicio.registrarEntrada(productoId: 'p1', cantidad: 4);
    expect(clave(peticiones[2]), clave(peticiones[0]));
  });

  test('rechazo definitivo: el reintento es una operación nueva', () async {
    final servicio = crear();
    final error422 = jsonEncode({
      'error': {'codigo': 'VALIDACION', 'mensaje': 'x', 'detalles': {}},
    });
    respuestas
      ..add(http.Response(error422, 422))
      ..add(http.Response('{}', 201));

    await expectLater(
      servicio.registrarEntrada(productoId: 'p1', cantidad: 4),
      throwsA(isA<ApiException>()),
    );
    await servicio.registrarEntrada(productoId: 'p1', cantidad: 4);
    expect(clave(peticiones[1]), isNot(clave(peticiones[0])));
  });
}
