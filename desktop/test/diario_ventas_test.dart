import 'dart:async';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:motostock_desktop/api/api_exception.dart';
import 'package:motostock_desktop/state/almacen.dart';
import 'package:motostock_desktop/state/diario_ventas.dart';

Map<String, dynamic> ventaJson(String id) => {
  'id': id,
  'codigo_venta': 'V-0001',
  'fecha': '2026-12-07T15:00:00Z',
  'estado': 'CONFIRMADA',
  'nombre_negocio': 'Repuestos de prueba',
  'subtotal_centimos': 2500,
  'descuento_centimos': 0,
  'total_centimos': 2500,
  'detalles': const [],
  'pagos': const [],
  'sincronizacion': 'SINCRONIZADA',
};

const cuerpoBase = {
  'productos': [
    {
      'producto_id': '7d3c1c8e-1111-4a5b-9c1d-000000000001',
      'cantidad': 1,
      'precio_unitario_centimos': 2500,
      'version_producto': 1,
    },
  ],
  'descuento_centimos': 0,
  'confirmar_total_cero': false,
  'pagos': [
    {'metodo': 'EFECTIVO', 'importe_centimos': 2500},
  ],
};

void main() {
  late Directory temporal;
  late Almacen almacen;

  setUp(() async {
    temporal = await Directory.systemTemp.createTemp('motostock_diario_');
    almacen = Almacen(
      nombreArchivo: 'venta_pendiente.json',
      directorio: () async => temporal,
    );
  });

  tearDown(() async {
    if (await temporal.exists()) await temporal.delete(recursive: true);
  });

  test(
    'persiste la venta antes de enviarla y la cierra al confirmar',
    () async {
      VentaPendiente? enDiscoAlEnviar;
      final diario = DiarioVentas(
        almacen: almacen,
        enviar: (pendiente) async {
          enDiscoAlEnviar = VentaPendiente.desde(await almacen.leer());
          return ventaJson(pendiente.ventaId);
        },
      );

      final resultado = await diario.confirmar(
        cuerpo: cuerpoBase,
        versionControl: 4,
      );

      expect(enDiscoAlEnviar, isNotNull);
      expect(enDiscoAlEnviar!.versionControl, 4);
      expect(resultado, isA<VentaConfirmada>());
      expect((resultado as VentaConfirmada).venta.id, enDiscoAlEnviar!.ventaId);
      expect(await diario.pendiente(), isNull);
    },
  );

  test('respuesta incierta conserva la venta y la verificación reenvía '
      'exactamente la misma operación', () async {
    final enviadas = <VentaPendiente>[];
    var fallar = true;
    final diario = DiarioVentas(
      almacen: almacen,
      enviar: (pendiente) async {
        enviadas.add(pendiente);
        if (fallar) throw TimeoutException('sin respuesta');
        return ventaJson(pendiente.ventaId);
      },
    );

    final primero = await diario.confirmar(
      cuerpo: cuerpoBase,
      versionControl: 7,
      generacion: 'gen-1',
    );
    expect(primero, isA<VentaIncierta>());
    expect(await diario.pendiente(), isNotNull);

    fallar = false;
    final verificado = await diario.verificar();

    expect(verificado, isA<VentaConfirmada>());
    expect(enviadas, hasLength(2));
    expect(enviadas[1].clave, enviadas[0].clave);
    expect(enviadas[1].ventaId, enviadas[0].ventaId);
    expect(enviadas[1].versionControl, 7);
    // El reintento lleva la generación persistida, no la vigente del cliente.
    expect(enviadas[1].generacion, 'gen-1');
    expect(enviadas[1].cuerpo, enviadas[0].cuerpo);
    expect(await diario.pendiente(), isNull);
  });

  test('con una venta pendiente no se envía una venta nueva', () async {
    var llamadas = 0;
    final diario = DiarioVentas(
      almacen: almacen,
      enviar: (pendiente) async {
        llamadas++;
        throw const SocketException('red caída');
      },
    );

    final primero = await diario.confirmar(
      cuerpo: cuerpoBase,
      versionControl: 1,
    );
    final segundo = await diario.confirmar(
      cuerpo: cuerpoBase,
      versionControl: 1,
    );

    expect(llamadas, 1);
    expect(segundo, isA<VentaIncierta>());
    expect(
      (segundo as VentaIncierta).pendiente.clave,
      (primero as VentaIncierta).pendiente.clave,
    );
  });

  test('un error 5xx es incierto y no cierra el diario', () async {
    final diario = DiarioVentas(
      almacen: almacen,
      enviar: (_) async => throw ApiException(
        status: 503,
        codigo: 'ERROR_HTTP',
        mensaje: 'Error del servidor (503).',
      ),
    );

    final resultado = await diario.confirmar(
      cuerpo: cuerpoBase,
      versionControl: 1,
    );

    expect(resultado, isA<VentaIncierta>());
    expect(await diario.pendiente(), isNotNull);
  });

  test('un 401 es incierto: la sesión pudo expirar tras confirmar', () async {
    final diario = DiarioVentas(
      almacen: almacen,
      enviar: (_) async => throw ApiException(
        status: 401,
        codigo: 'NO_AUTENTICADO',
        mensaje: 'Inicia sesión para continuar.',
      ),
    );

    final resultado = await diario.confirmar(
      cuerpo: cuerpoBase,
      versionControl: 1,
    );

    expect(resultado, isA<VentaIncierta>());
    expect(await diario.pendiente(), isNotNull);
  });

  test('un rechazo definitivo del servidor cierra el diario', () async {
    final diario = DiarioVentas(
      almacen: almacen,
      enviar: (_) async => throw ApiException(
        status: 409,
        codigo: 'STOCK_INSUFICIENTE',
        mensaje: 'Stock insuficiente.',
      ),
    );

    final resultado = await diario.confirmar(
      cuerpo: cuerpoBase,
      versionControl: 1,
    );

    expect(resultado, isA<VentaRechazada>());
    expect((resultado as VentaRechazada).error.codigo, 'STOCK_INSUFICIENTE');
    expect(await diario.pendiente(), isNull);
  });

  test('si no puede persistir no envía la venta', () async {
    var llamadas = 0;
    final diario = DiarioVentas(
      almacen: Almacen(
        nombreArchivo: 'venta_pendiente.json',
        directorio: () async => throw const FileSystemException('sin disco'),
      ),
      enviar: (_) async {
        llamadas++;
        return null;
      },
    );

    await expectLater(
      diario.confirmar(cuerpo: cuerpoBase, versionControl: 1),
      throwsA(isA<FileSystemException>()),
    );
    expect(llamadas, 0);
  });

  test('descartar solo borra el registro local', () async {
    final diario = DiarioVentas(
      almacen: almacen,
      enviar: (_) async => throw TimeoutException('sin respuesta'),
    );
    await diario.confirmar(cuerpo: cuerpoBase, versionControl: 1);

    await diario.descartar();

    expect(await diario.pendiente(), isNull);
  });
}
