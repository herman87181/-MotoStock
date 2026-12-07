import 'package:flutter_test/flutter_test.dart';
import 'package:motostock_desktop/api/models.dart';
import 'package:motostock_desktop/screens/configuracion_screen.dart';
import 'package:motostock_desktop/screens/inventario_screen.dart';

void main() {
  group('dinero en céntimos', () {
    test('convierte texto a céntimos sin punto flotante', () {
      expect(centimosDesdeTexto('25'), 2500);
      expect(centimosDesdeTexto('25.5'), 2550);
      expect(centimosDesdeTexto('25,05'), 2505);
      expect(centimosDesdeTexto('0.10'), 10);
      expect(centimosDesdeTexto('1.005'), isNull);
      expect(centimosDesdeTexto('abc'), isNull);
    });

    test('formatea soles con dos decimales', () {
      expect(soles(2550), contains('25.50'));
      expect(soles(5), contains('0.05'));
    });
  });

  group('movimientos de inventario', () {
    test('entrada exige cantidad positiva', () {
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.entrada,
          stockActual: 0,
          cantidad: 0,
          motivo: '',
        ),
        isNotNull,
      );
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.entrada,
          stockActual: 0,
          cantidad: 5,
          motivo: '',
        ),
        isNull,
      );
    });

    test('salida no puede superar el stock y exige motivo', () {
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.salida,
          stockActual: 3,
          cantidad: 4,
          motivo: 'daño',
        ),
        isNotNull,
      );
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.salida,
          stockActual: 3,
          cantidad: 3,
          motivo: ' ',
        ),
        isNotNull,
      );
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.salida,
          stockActual: 3,
          cantidad: 3,
          motivo: 'daño',
        ),
        isNull,
      );
    });

    test('ajuste no deja stock negativo ni acepta cero', () {
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.ajuste,
          stockActual: 2,
          cantidad: -3,
          motivo: 'conteo',
        ),
        isNotNull,
      );
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.ajuste,
          stockActual: 2,
          cantidad: 0,
          motivo: 'conteo',
        ),
        isNotNull,
      );
      expect(
        validarMovimiento(
          tipo: TipoMovimiento.ajuste,
          stockActual: 2,
          cantidad: -2,
          motivo: 'conteo',
        ),
        isNull,
      );
    });

    test('estado de stock: agotado y bajo mínimo', () {
      expect(estadoStock(0, 3), 'Agotado');
      expect(estadoStock(0, null), 'Agotado');
      expect(estadoStock(3, 3), 'Stock bajo');
      expect(estadoStock(4, 3), isNull);
      expect(estadoStock(1, null), isNull);
    });
  });

  group('cambio de contraseña', () {
    test('aplica las mismas reglas que el servidor', () {
      expect(
        validarCambioPassword(actual: '', nueva: 'x' * 12, repetida: 'x' * 12),
        isNotNull,
      );
      expect(
        validarCambioPassword(actual: 'a', nueva: 'corta', repetida: 'corta'),
        isNotNull,
      );
      expect(
        validarCambioPassword(
          actual: 'a',
          nueva: ' espacio-inicial',
          repetida: ' espacio-inicial',
        ),
        isNotNull,
      );
      expect(
        validarCambioPassword(
          actual: 'a',
          nueva: 'NuevaClave-2026',
          repetida: 'NuevaClave-2027',
        ),
        isNotNull,
      );
      expect(
        validarCambioPassword(
          actual: 'a',
          nueva: 'NuevaClave-2026',
          repetida: 'NuevaClave-2026',
        ),
        isNull,
      );
    });
  });
}
