import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:motostock_lite/theme.dart';
import 'package:motostock_lite/widgets/comunes.dart';

Widget _envolver(Widget child) {
  return MaterialApp(
    theme: temaMotoStock(),
    home: Scaffold(body: SingleChildScrollView(child: child)),
  );
}

void main() {
  testWidgets('las tarjetas y etiquetas conservan el estilo de MotoStock',
      (tester) async {
    await tester.pumpWidget(
      _envolver(
        const Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Tarjeta(
              titulo: 'Inventario',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Dato(etiqueta: 'Stock', valor: '12', destacado: true),
                  EtiquetaEstado(texto: 'Activo'),
                ],
              ),
            ),
            Aviso(texto: 'Producto sin movimientos.'),
            MensajeVacio(titulo: 'Sin productos', detalle: 'Crea uno.'),
          ],
        ),
      ),
    );

    expect(find.text('Inventario'), findsOneWidget);
    expect(find.text('Stock'), findsOneWidget);
    expect(find.text('12'), findsOneWidget);
    expect(find.text('Activo'), findsOneWidget);
    expect(find.text('Producto sin movimientos.'), findsOneWidget);
    expect(find.text('Sin productos'), findsOneWidget);
    expect(find.byIcon(Icons.inbox_outlined), findsOneWidget);
  });

  testWidgets('confirmar devuelve la decisión del diálogo', (tester) async {
    late Future<bool> respuesta;
    await tester.pumpWidget(
      MaterialApp(
        home: Builder(
          builder: (context) => Scaffold(
            body: TextButton(
              onPressed: () {
                respuesta = confirmar(
                  context,
                  titulo: 'Desactivar',
                  mensaje: '¿Continuar?',
                );
              },
              child: const Text('Abrir'),
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.text('Abrir'));
    await tester.pumpAndSettle();
    expect(find.text('Desactivar'), findsOneWidget);
    expect(find.text('¿Continuar?'), findsOneWidget);

    await tester.tap(find.text('Confirmar'));
    await tester.pumpAndSettle();
    expect(await respuesta, isTrue);
  });

  testWidgets('mostrarSnack muestra el mensaje', (tester) async {
    await tester.pumpWidget(
      const MaterialApp(home: Scaffold(body: SizedBox())),
    );
    final contexto = tester.element(find.byType(Scaffold));
    mostrarSnack(contexto, 'Guardado correctamente.');
    await tester.pump();
    expect(find.text('Guardado correctamente.'), findsOneWidget);
  });
}
