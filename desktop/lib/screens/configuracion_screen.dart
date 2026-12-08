import 'package:material_ui/material_ui.dart';

import '../state/app_state.dart';
import '../theme.dart';
import '../widgets/comunes.dart';

/// Valida el cambio de contraseña igual que el servidor. Devuelve error o null.
String? validarCambioPassword({
  required String actual,
  required String nueva,
  required String repetida,
}) {
  if (actual.isEmpty) return 'Ingresa tu contraseña actual.';
  if (nueva.length < 12) {
    return 'La nueva contraseña debe tener al menos 12 caracteres.';
  }
  if (nueva.length > 256) return 'La nueva contraseña es demasiado larga.';
  if (nueva.trim() != nueva) {
    return 'La nueva contraseña no debe tener espacios en los extremos.';
  }
  if (nueva != repetida) return 'Las contraseñas nuevas no coinciden.';
  if (nueva == actual) return 'La nueva contraseña debe ser distinta.';
  return null;
}

class PantallaConfiguracion extends StatefulWidget {
  const PantallaConfiguracion({super.key, required this.state});

  final AppState state;

  @override
  State<PantallaConfiguracion> createState() => _PantallaConfiguracionState();
}

class _PantallaConfiguracionState extends State<PantallaConfiguracion> {
  final _nombre = TextEditingController();
  final _actual = TextEditingController();
  final _nueva = TextEditingController();
  final _repetida = TextEditingController();
  bool _guardandoNombre = false;
  bool _cambiandoPassword = false;
  String? _errorPassword;

  AppState get estado => widget.state;

  @override
  void initState() {
    super.initState();
    _nombre.text = estado.configuracion?.nombreNegocio ?? '';
    if (estado.configuracion == null) {
      estado.refrescarConfiguracion().then((_) {
        if (mounted) _nombre.text = estado.configuracion?.nombreNegocio ?? '';
      });
    }
  }

  @override
  void dispose() {
    _nombre.dispose();
    _actual.dispose();
    _nueva.dispose();
    _repetida.dispose();
    super.dispose();
  }

  Future<void> _guardarNombre() async {
    final nombre = _nombre.text.trim();
    if (nombre.isEmpty) {
      mostrarSnack(
        context,
        'El nombre del negocio es obligatorio.',
        error: true,
      );
      return;
    }
    setState(() => _guardandoNombre = true);
    await estado.guardarConfiguracion(nombre);
    if (!mounted) return;
    setState(() {
      _guardandoNombre = false;
      _nombre.text = estado.configuracion?.nombreNegocio ?? nombre;
    });
  }

  Future<void> _cambiarPassword() async {
    final error = validarCambioPassword(
      actual: _actual.text,
      nueva: _nueva.text,
      repetida: _repetida.text,
    );
    setState(() => _errorPassword = error);
    if (error != null) return;
    setState(() => _cambiandoPassword = true);
    try {
      await estado.servicio.cambiarPassword(
        actual: _actual.text,
        nuevo: _nueva.text,
      );
      _actual.clear();
      _nueva.clear();
      _repetida.clear();
      // El servidor revoca todas las sesiones al cambiar la contraseña.
      await estado.cerrarSesion(soloLocal: true);
      estado.mostrarAviso(
        'Contraseña actualizada. Inicia sesión con la nueva contraseña.',
      );
    } catch (error) {
      if (mounted) setState(() => _errorPassword = mensajeDeError(error));
    } finally {
      if (mounted) setState(() => _cambiandoPassword = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final sesion = estado.sesion;
    final configuracion = estado.configuracion;
    return SingleChildScrollView(
      padding: const EdgeInsets.all(20),
      child: Align(
        alignment: Alignment.topLeft,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 720),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(
                'Configuración',
                style: Theme.of(context).textTheme.headlineSmall
                    ?.copyWith(fontWeight: FontWeight.w800),
              ),
              const Text(
                'Datos del negocio y de tu sesión.',
                style: TextStyle(color: textoSuave),
              ),
              const SizedBox(height: 16),
              Tarjeta(
                titulo: 'Negocio',
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    TextField(
                      controller: _nombre,
                      maxLength: 120,
                      decoration: const InputDecoration(
                        labelText: 'Nombre del negocio',
                        helperText: 'Aparece en los comprobantes internos.',
                      ),
                    ),
                    const SizedBox(height: 8),
                    if (configuracion != null)
                      Text(
                        'Moneda ${configuracion.moneda} · '
                        'Zona horaria ${configuracion.zonaHoraria}',
                        style: const TextStyle(color: textoSuave, fontSize: 12),
                      ),
                    const SizedBox(height: 12),
                    if (!estado.tieneAutoridad)
                      const Padding(
                        padding: EdgeInsets.only(bottom: 12),
                        child: Aviso(
                          texto:
                              'Solo el dispositivo con autoridad comercial '
                              'puede cambiar el nombre del negocio.',
                        ),
                      ),
                    Align(
                      alignment: Alignment.centerLeft,
                      child: FilledButton(
                        onPressed: _guardandoNombre || !estado.tieneAutoridad
                            ? null
                            : _guardarNombre,
                        child: Text(
                          _guardandoNombre ? 'Guardando…' : 'Guardar nombre',
                        ),
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 14),
              Tarjeta(
                titulo: 'Cambiar contraseña',
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    TextField(
                      controller: _actual,
                      obscureText: true,
                      decoration: const InputDecoration(
                        labelText: 'Contraseña actual',
                      ),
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
                      onSubmitted: (_) => _cambiarPassword(),
                    ),
                    const SizedBox(height: 12),
                    const Text(
                      'Al cambiarla se cierran todas las sesiones, también la '
                      'de esta PC.',
                      style: TextStyle(color: textoSuave, fontSize: 12),
                    ),
                    if (_errorPassword != null) ...[
                      const SizedBox(height: 12),
                      Aviso(texto: _errorPassword!, esError: true),
                    ],
                    const SizedBox(height: 12),
                    Align(
                      alignment: Alignment.centerLeft,
                      child: FilledButton(
                        onPressed: _cambiandoPassword ? null : _cambiarPassword,
                        child: Text(
                          _cambiandoPassword
                              ? 'Cambiando…'
                              : 'Cambiar contraseña',
                        ),
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 14),
              Tarjeta(
                titulo: 'Sesión y conexión',
                child: Wrap(
                  spacing: 28,
                  runSpacing: 12,
                  children: [
                    Dato(
                      etiqueta: 'Usuario',
                      valor: sesion?.usuario.nombreUsuario ?? '—',
                    ),
                    Dato(
                      etiqueta: 'Esta PC',
                      valor: sesion?.dispositivo.nombre ?? '—',
                    ),
                    Dato(etiqueta: 'API', valor: estado.baseUrl),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
