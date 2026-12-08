import 'package:material_ui/material_ui.dart';

import 'screens/cambio_password_screen.dart';
import 'screens/home_shell.dart';
import 'screens/login_screen.dart';
import 'state/app_state.dart';
import 'theme.dart';
import 'widgets/comunes.dart';

void main() {
  final estado = AppState();
  runApp(MotoStockApp(state: estado));
  estado.iniciar();
}

class MotoStockApp extends StatelessWidget {
  const MotoStockApp({super.key, required this.state});

  final AppState state;

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'MotoStock',
      debugShowCheckedModeBanner: false,
      theme: temaMotoStock(),
      home: ListenableBuilder(
        listenable: state,
        builder: (context, _) {
          if (state.iniciando) {
            return const Scaffold(
              body: Cargando(mensaje: 'Restaurando la sesión…'),
            );
          }
          if (!state.autenticado) return PantallaLogin(state: state);
          if (state.debeCambiarPassword) {
            return PantallaCambioPassword(state: state);
          }
          return PantallaPrincipal(state: state);
        },
      ),
    );
  }
}
