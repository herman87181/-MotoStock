import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:motostock_desktop/main.dart';
import 'package:motostock_desktop/screens/login_screen.dart';
import 'package:motostock_desktop/state/almacen.dart';
import 'package:motostock_desktop/state/app_state.dart';

void main() {
  testWidgets('sin sesión guardada muestra el inicio de sesión', (
    tester,
  ) async {
    final temporal = Directory.systemTemp.createTempSync('motostock_app_');
    addTearDown(() => temporal.deleteSync(recursive: true));
    final estado = AppState(
      almacen: Almacen(directorio: () async => temporal),
      diarioAlmacen: Almacen(
        nombreArchivo: 'venta_pendiente.json',
        directorio: () async => temporal,
      ),
    );

    await tester.pumpWidget(MotoStockApp(state: estado));
    await tester.runAsync(estado.iniciar);
    await tester.pump();

    expect(find.byType(PantallaLogin), findsOneWidget);
  });
}
