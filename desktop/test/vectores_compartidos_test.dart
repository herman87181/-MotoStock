import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:motostock_desktop/utils/codigos.dart';
import 'package:motostock_desktop/utils/devoluciones.dart';

/// Mismos vectores que ejecutan el backend (Python) y Android (Kotlin).
void main() {
  final vectores = jsonDecode(
    File('../contracts/vectores_compartidos.json').readAsStringSync(),
  ) as Map<String, dynamic>;

  test('importe de devolución con piso acumulado', () {
    for (final caso in vectores['importe_devolucion'] as List) {
      var devueltas = 0;
      var importe = 0;
      for (final paso in caso['pasos'] as List) {
        final calculado = importeDevolucion(
          totalLinea: caso['total_linea'] as int,
          cantidadVendida: caso['cantidad_vendida'] as int,
          devueltasAntes: devueltas,
          importeAntes: importe,
          cantidad: paso['cantidad'] as int,
        );
        expect(calculado, paso['importe'], reason: '$caso');
        devueltas += paso['cantidad'] as int;
        importe += calculado;
      }
      if (devueltas == caso['cantidad_vendida']) {
        expect(importe, caso['total_linea']);
      }
    }
  });

  test('validación de códigos', () {
    for (final caso in vectores['validacion_codigos'] as List) {
      final valido = validarCodigo(caso['codigo'], caso['formato']) == null;
      expect(valido, caso['valido'], reason: '$caso');
    }
  });

  test('equivalencias UPC-A / EAN-13', () {
    for (final caso in vectores['equivalencias_codigo'] as List) {
      expect(variantesEquivalentes(caso['codigo']), caso['variantes']);
    }
  });

  test('solo se quitan delimitadores de transporte', () {
    expect(limpiarTransporte('\r\nABC-1\t'), 'ABC-1');
    expect(limpiarTransporte(' ABC '), ' ABC ');
  });

  test('una devolución mayor a lo pendiente se rechaza', () {
    expect(
      () => importeDevolucion(
        totalLinea: 100,
        cantidadVendida: 2,
        devueltasAntes: 2,
        importeAntes: 100,
        cantidad: 1,
      ),
      throwsArgumentError,
    );
  });

  test('aptas y dañadas de la misma línea suman como un solo paso', () {
    const linea = LineaDevolvible(
      detalleVentaId: 'd1',
      cantidad: 3,
      totalCentimos: 2000,
    );
    final calculo = calcularDevolucion(
      lineas: const [linea],
      previas: const {},
      cantidades: const {'d1': CantidadesDevolucion(aptas: 1, danadas: 1)},
    );
    expect(calculo.importeCentimos, 1333); // ⌊2000 × 2 / 3⌋
    expect(calculo.detalles, [
      {'detalle_venta_id': 'd1', 'cantidad': 1, 'reingresa_stock': true},
      {'detalle_venta_id': 'd1', 'cantidad': 1, 'reingresa_stock': false},
    ]);
    final resto = calcularDevolucion(
      lineas: const [linea],
      previas: {'d1': const DevueltoLinea(cantidad: 2, importeCentimos: 1333)},
      cantidades: const {'d1': CantidadesDevolucion(aptas: 1)},
    );
    expect(resto.importeCentimos, 667);
  });
}
