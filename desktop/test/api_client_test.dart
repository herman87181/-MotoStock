import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:motostock_desktop/api/api_client.dart';
import 'package:motostock_desktop/api/api_exception.dart';

void main() {
  test('una operación comercial usa la clave y versión indicadas', () async {
    final recibidas = <http.Request>[];
    final cliente = ApiClient(
      baseUrl: 'http://api.prueba/api/v1',
      cliente: MockClient((peticion) async {
        recibidas.add(peticion);
        return http.Response('{"ok":true}', 200);
      }),
    )..accessToken = 'token-de-prueba';
    cliente.controlVersion = 9;
    cliente.generacionServidor = 'generacion-vigente';

    await cliente.post(
      '/ventas',
      comercial: true,
      idempotencyKey: '3f1c4e2a-0000-4000-8000-000000000001',
      controlVersion: 5,
      body: {'id': 'x'},
    );
    await cliente.post(
      '/ventas',
      comercial: true,
      controlVersion: 5,
      generacion: 'generacion-del-diario',
      body: {'id': 'y'},
    );

    final cabeceras = recibidas.first.headers;
    expect(
      cabeceras['Idempotency-Key'],
      '3f1c4e2a-0000-4000-8000-000000000001',
    );
    expect(cabeceras['X-Control-Version'], '5');
    // ADR-0004: toda mutación comercial lleva la generación del servidor.
    expect(cabeceras['X-Generacion-Servidor'], 'generacion-vigente');
    expect(
      recibidas.last.headers['X-Generacion-Servidor'],
      'generacion-del-diario',
    );
  });

  test('tras renovar la sesión reintenta con la misma clave', () async {
    final claves = <String?>[];
    var primera = true;
    final cliente =
        ApiClient(
            baseUrl: 'http://api.prueba/api/v1',
            cliente: MockClient((peticion) async {
              if (peticion.url.path.endsWith('/auth/refresh')) {
                return http.Response(
                  jsonEncode({
                    'access_token': 'nuevo',
                    'refresh_token': 'nuevo-refresh',
                    'expiracion': '2026-12-07T23:00:00Z',
                    'usuario': {'id': 'u', 'nombre_usuario': 'dueno'},
                    'dispositivo': {
                      'id': 'd',
                      'nombre': 'PC',
                      'tipo': 'DESKTOP',
                    },
                    'control': {
                      'estado': 'DESKTOP_ACTIVE',
                      'dispositivo_autorizado_id': 'd',
                      'version_control': 3,
                      'generacion_servidor': 'g',
                      'ultimo_cursor': 0,
                    },
                  }),
                  200,
                );
              }
              claves.add(peticion.headers['Idempotency-Key']);
              if (primera) {
                primera = false;
                return http.Response('', 401);
              }
              return http.Response('{"ok":true}', 200);
            }),
          )
          ..accessToken = 'viejo'
          ..refreshToken = 'refresh';

    await cliente.post('/ventas', comercial: true, body: {'id': 'x'});

    expect(claves, hasLength(2));
    expect(claves[0], claves[1]);
  });

  test('varias peticiones con 401 comparten una sola renovación', () async {
    var renovaciones = 0;
    final cliente =
        ApiClient(
            baseUrl: 'http://api.prueba/api/v1',
            cliente: MockClient((peticion) async {
              if (peticion.url.path.endsWith('/auth/refresh')) {
                renovaciones++;
                await Future<void>.delayed(const Duration(milliseconds: 20));
                return http.Response(jsonEncode(_sesionJson('nuevo')), 200);
              }
              final autorizado =
                  peticion.headers['Authorization'] == 'Bearer nuevo';
              return http.Response(
                autorizado ? '{"ok":true}' : '',
                autorizado ? 200 : 401,
              );
            }),
          )
          ..accessToken = 'viejo'
          ..refreshToken = 'refresh';

    await Future.wait([
      cliente.get('/productos'),
      cliente.get('/categorias'),
      cliente.get('/inventario'),
    ]);

    expect(renovaciones, 1);
  });

  test('clasifica qué errores son rechazo definitivo', () {
    ApiException con(int status) =>
        ApiException(status: status, codigo: 'X', mensaje: 'x');
    expect(con(409).esRechazoDefinitivo, isTrue);
    expect(con(422).esRechazoDefinitivo, isTrue);
    expect(con(401).esRechazoDefinitivo, isFalse);
    expect(con(408).esRechazoDefinitivo, isFalse);
    expect(con(429).esRechazoDefinitivo, isFalse);
    expect(con(500).esRechazoDefinitivo, isFalse);
    expect(con(503).esRechazoDefinitivo, isFalse);
  });

  test('nuevoUuid genera UUID v4 válidos y distintos', () {
    final patron = RegExp(
      r'^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$',
    );
    final generados = {for (var i = 0; i < 200; i++) nuevoUuid()};
    expect(generados, hasLength(200));
    expect(generados.every(patron.hasMatch), isTrue);
  });
}

Map<String, dynamic> _sesionJson(String access) => {
  'access_token': access,
  'refresh_token': '$access-refresh',
  'expiracion': '2026-12-07T23:00:00Z',
  'usuario': {'id': 'u', 'nombre_usuario': 'dueno'},
  'dispositivo': {'id': 'd', 'nombre': 'PC', 'tipo': 'DESKTOP'},
  'control': {
    'estado': 'DESKTOP_ACTIVE',
    'dispositivo_autorizado_id': 'd',
    'version_control': 3,
    'generacion_servidor': 'g',
    'ultimo_cursor': 0,
  },
};
