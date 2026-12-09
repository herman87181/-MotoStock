import 'package:material_ui/material_ui.dart';

import 'datos/repositorio.dart';
import 'estado/app_estado.dart';
import 'screens/home_shell.dart';
import 'theme.dart';
import 'widgets/comunes.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  try {
    final repositorio = await Repositorio.abrir();
    final estado = AppState(repositorio);
    runApp(MotoStockApp(state: estado));
    await estado.iniciar();
  } catch (error) {
    runApp(_AplicacionError(mensaje: '$error'));
  }
}

class MotoStockApp extends StatelessWidget {
  const MotoStockApp({super.key, required this.state});

  final AppState state;

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'MotoStock Lite',
      debugShowCheckedModeBanner: false,
      theme: temaMotoStock(),
      home: ListenableBuilder(
        listenable: state,
        builder: (context, _) {
          if (state.iniciando) {
            return const Scaffold(
              body: Cargando(mensaje: 'Abriendo la base de datos local…'),
            );
          }
          if (state.configuracion == null) {
            return Scaffold(
              body: MensajeVacio(
                titulo: 'No se pudo abrir MotoStock Lite',
                detalle: state.error ?? 'Error desconocido.',
                icono: Icons.error_outline,
                accion: FilledButton.icon(
                  onPressed: state.iniciar,
                  icon: const Icon(Icons.refresh),
                  label: const Text('Reintentar'),
                ),
              ),
            );
          }
          return PantallaPrincipal(state: state);
        },
      ),
    );
  }
}

class _AplicacionError extends StatelessWidget {
  const _AplicacionError({required this.mensaje});

  final String mensaje;

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'MotoStock Lite',
      debugShowCheckedModeBanner: false,
      theme: temaMotoStock(),
      home: Scaffold(
        body: Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 640),
            child: Padding(
              padding: const EdgeInsets.all(24),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Icon(
                    Icons.error_outline,
                    size: 48,
                    color: Color(0xFF9B1C1C),
                  ),
                  const SizedBox(height: 16),
                  Text(
                    'No se pudo iniciar MotoStock Lite',
                    style: Theme.of(context).textTheme.titleLarge,
                  ),
                  const SizedBox(height: 10),
                  SelectableText(
                    mensaje,
                    textAlign: TextAlign.center,
                    style: const TextStyle(color: textoSuave),
                  ),
                  const SizedBox(height: 18),
                  const Text(
                    'Verifica que la carpeta de datos de la aplicación tenga '
                    'permisos de escritura y vuelve a abrir la aplicación.',
                    textAlign: TextAlign.center,
                    style: TextStyle(fontSize: 12, color: textoSuave),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
