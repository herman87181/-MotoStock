import 'package:material_ui/material_ui.dart';

import '../screens/configuracion_screen.dart' show validarCambioPassword;
import '../state/app_state.dart';
import '../theme.dart';
import 'comunes.dart';

/// Formulario de cambio de contraseña, usado en Configuración y en el cambio
/// obligatorio tras un reset administrativo (docs/08, H-23).
///
/// El servidor revoca todas las sesiones al cambiarla: al terminar se cierra la
/// sesión local y se pide entrar con la nueva contraseña.
class FormularioPassword extends StatefulWidget {
  const FormularioPassword({super.key, required this.state, this.textoBoton});

  final AppState state;
  final String? textoBoton;

  @override
  State<FormularioPassword> createState() => _FormularioPasswordState();
}

class _FormularioPasswordState extends State<FormularioPassword> {
  final _actual = TextEditingController();
  final _nueva = TextEditingController();
  final _repetida = TextEditingController();
  bool _cambiando = false;
  String? _error;

  @override
  void dispose() {
    _actual.dispose();
    _nueva.dispose();
    _repetida.dispose();
    super.dispose();
  }

  Future<void> _cambiar() async {
    final error = validarCambioPassword(
      actual: _actual.text,
      nueva: _nueva.text,
      repetida: _repetida.text,
    );
    setState(() => _error = error);
    if (error != null) return;
    setState(() => _cambiando = true);
    try {
      await widget.state.servicio.cambiarPassword(
        actual: _actual.text,
        nuevo: _nueva.text,
      );
      _actual.clear();
      _nueva.clear();
      _repetida.clear();
      await widget.state.cerrarSesion(soloLocal: true);
      widget.state.mostrarAviso(
        'Contraseña actualizada. Inicia sesión con la nueva contraseña.',
      );
    } catch (error) {
      if (mounted) setState(() => _error = mensajeDeError(error));
    } finally {
      if (mounted) setState(() => _cambiando = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        TextField(
          controller: _actual,
          obscureText: true,
          autofocus: true,
          decoration: const InputDecoration(labelText: 'Contraseña actual'),
        ),
        const SizedBox(height: 12),
        TextField(
          controller: _nueva,
          obscureText: true,
          decoration: const InputDecoration(
            labelText: 'Nueva contraseña (mínimo 12 caracteres)',
          ),
        ),
        const SizedBox(height: 12),
        TextField(
          controller: _repetida,
          obscureText: true,
          decoration: const InputDecoration(
            labelText: 'Repite la nueva contraseña',
          ),
          onSubmitted: (_) => _cambiar(),
        ),
        const SizedBox(height: 12),
        const Text(
          'Al cambiarla se cierran todas las sesiones, también la de esta PC.',
          style: TextStyle(color: textoSuave, fontSize: 12),
        ),
        if (_error != null) ...[
          const SizedBox(height: 12),
          Aviso(texto: _error!, esError: true),
        ],
        const SizedBox(height: 12),
        Align(
          alignment: Alignment.centerLeft,
          child: FilledButton(
            onPressed: _cambiando ? null : _cambiar,
            child: Text(
              _cambiando
                  ? 'Cambiando…'
                  : (widget.textoBoton ?? 'Cambiar contraseña'),
            ),
          ),
        ),
      ],
    );
  }
}
