import 'package:material_ui/material_ui.dart';

void main() {
  runApp(const MotoStockApp());
}

class MotoStockApp extends StatelessWidget {
  const MotoStockApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'MotoStock',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: const Color(0xFF14532D)),
        useMaterial3: true,
      ),
      home: const PantallaFaseCero(),
    );
  }
}

class PantallaFaseCero extends StatelessWidget {
  const PantallaFaseCero({super.key});

  @override
  Widget build(BuildContext context) {
    final texto = Theme.of(context).textTheme;
    return Scaffold(
      body: Center(
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Text('MotoStock', style: texto.headlineMedium),
            const SizedBox(height: 8),
            Text('Fase 0 · esqueleto verificable', style: texto.bodyLarge),
          ],
        ),
      ),
    );
  }
}
