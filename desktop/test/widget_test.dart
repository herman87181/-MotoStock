import 'package:flutter_test/flutter_test.dart';
import 'package:motostock_desktop/main.dart';

void main() {
  testWidgets('la pantalla de fase 0 muestra la identidad de MotoStock', (
    tester,
  ) async {
    await tester.pumpWidget(const MotoStockApp());

    expect(find.text('MotoStock'), findsOneWidget);
    expect(find.text('Fase 0 · esqueleto verificable'), findsOneWidget);
  });
}
