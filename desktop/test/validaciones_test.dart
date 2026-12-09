import 'package:flutter_test/flutter_test.dart';
import 'package:motostock_lite/screens/inventario_screen.dart';

void main() {
  group('validarMovimiento', () {
    test('entrada exige cantidad positiva y no exige motivo', () {
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.entrada,
          stockActual: 3,
          cantidad: 2,
          motivo: '',
        ),
        isNull,
      );
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.entrada,
          stockActual: 3,
          cantidad: 0,
          motivo: '',
        ),
        isNotNull,
      );
    });

    test('salida no puede superar el stock y exige motivo', () {
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.salida,
          stockActual: 3,
          cantidad: 4,
          motivo: 'Pérdida',
        ),
        contains('No hay stock suficiente'),
      );
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.salida,
          stockActual: 3,
          cantidad: 2,
          motivo: '   ',
        ),
        contains('motivo'),
      );
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.salida,
          stockActual: 3,
          cantidad: 2,
          motivo: 'Pérdida',
        ),
        isNull,
      );
    });

    test('ajuste con signo y stock resultante no negativo', () {
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.ajuste,
          stockActual: 3,
          cantidad: -4,
          motivo: 'Conteo',
        ),
        contains('negativo'),
      );
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.ajuste,
          stockActual: 3,
          cantidad: 0,
          motivo: 'Conteo',
        ),
        contains('cero'),
      );
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.ajuste,
          stockActual: 3,
          cantidad: -2,
          motivo: 'Conteo',
        ),
        isNull,
      );
    });

    test('cantidad nula', () {
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.entrada,
          stockActual: 3,
          cantidad: null,
          motivo: '',
        ),
        isNotNull,
      );
    });
  });

  test('estadoStock distingue agotado, bajo y normal', () {
    expect(estadoStock(0, null), 'Agotado');
    expect(estadoStock(2, 2), 'Stock bajo');
    expect(estadoStock(3, 2), isNull);
    expect(estadoStock(1, null), isNull);
  });
}
