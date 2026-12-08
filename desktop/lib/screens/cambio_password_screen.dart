import 'package:material_ui/material_ui.dart';

import '../state/app_state.dart';
import '../theme.dart';
import '../widgets/comunes.dart';
import '../widgets/formulario_password.dart';

/// Pantalla obligatoria cuando la contraseña es temporal (reset administrativo):
/// el servidor solo permite cambiarla o cerrar sesión (H-23).
class PantallaCambioPassword extends StatelessWidget {
  const PantallaCambioPassword({super.key, required this.state});

  final AppState state;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: Center(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(24),
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 480),
            child: Tarjeta(
              titulo: 'Cambia tu contraseña',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  const Text(
                    'Tu contraseña es temporal. Elige una nueva para continuar; '
                    'hasta entonces no se pueden consultar ni registrar datos.',
                    style: TextStyle(color: textoSuave),
                  ),
                  const SizedBox(height: 16),
                  FormularioPassword(
                    state: state,
                    textoBoton: 'Guardar y volver a entrar',
                  ),
                  const SizedBox(height: 8),
                  Align(
                    alignment: Alignment.centerLeft,
                    child: TextButton(
                      onPressed: () => state.cerrarSesion(),
                      child: const Text('Cerrar sesión'),
                    ),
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
