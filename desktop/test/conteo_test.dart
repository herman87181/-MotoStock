import 'package:flutter_test/flutter_test.dart';
import 'package:motostock_desktop/utils/conteo.dart';

void main() {
  test('sin stock vigente no hay aviso (producto no cargado)', () {
    expect(stockCambioEnConteo(5, null), isFalse);
  });

  test('solo avisa cuando el stock actual difiere del esperado', () {
    expect(stockCambioEnConteo(5, 5), isFalse);
    expect(stockCambioEnConteo(5, 4), isTrue);
    expect(stockCambioEnConteo(5, 6), isTrue);
    expect(stockCambioEnConteo(0, 0), isFalse);
  });
}
