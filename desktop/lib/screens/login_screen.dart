import 'package:material_ui/material_ui.dart';

import '../state/app_state.dart';
import '../theme.dart';
import '../widgets/comunes.dart';

class PantallaLogin extends StatefulWidget {
  const PantallaLogin({super.key, required this.state});

  final AppState state;

  @override
  State<PantallaLogin> createState() => _PantallaLoginState();
}

class _PantallaLoginState extends State<PantallaLogin> {
  final _formulario = GlobalKey<FormState>();
  final _usuario = TextEditingController();
  final _password = TextEditingController();
  final _equipo = TextEditingController(text: 'PC principal');
  late final TextEditingController _url;
  bool _verPassword = false;
  bool _mostrarAvanzado = false;

  @override
  void initState() {
    super.initState();
    _url = TextEditingController(text: widget.state.baseUrl);
  }

  @override
  void dispose() {
    _usuario.dispose();
    _password.dispose();
    _equipo.dispose();
    _url.dispose();
    super.dispose();
  }

  Future<void> _entrar() async {
    if (!_formulario.currentState!.validate()) return;
    widget.state.cambiarBaseUrl(_url.text);
    await widget.state.iniciarSesion(
      usuario: _usuario.text.trim(),
      password: _password.text,
      nombreEquipo: _equipo.text.trim(),
    );
  }

  @override
  Widget build(BuildContext context) {
    final estado = widget.state;
    return Scaffold(
      body: LayoutBuilder(
        builder: (context, restricciones) {
          final ancho = restricciones.maxWidth;
          final formulario = _Formulario(
            estado: estado,
            formulario: _formulario,
            usuario: _usuario,
            password: _password,
            equipo: _equipo,
            url: _url,
            verPassword: _verPassword,
            mostrarAvanzado: _mostrarAvanzado,
            alCambiarVerPassword: () =>
                setState(() => _verPassword = !_verPassword),
            alCambiarAvanzado: () =>
                setState(() => _mostrarAvanzado = !_mostrarAvanzado),
            alEntrar: _entrar,
          );
          if (ancho < 860) {
            return SingleChildScrollView(
              padding: const EdgeInsets.all(24),
              child: Center(
                child: ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 460),
                  child: Column(
                    children: [
                      const _Marca(compacta: true),
                      const SizedBox(height: 28),
                      formulario,
                    ],
                  ),
                ),
              ),
            );
          }
          return Row(
            children: [
              const Expanded(flex: 5, child: _Marca()),
              Expanded(
                flex: 4,
                child: Container(
                  color: Colors.white,
                  child: Center(
                    child: SingleChildScrollView(
                      padding: const EdgeInsets.all(40),
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(maxWidth: 420),
                        child: formulario,
                      ),
                    ),
                  ),
                ),
              ),
            ],
          );
        },
      ),
    );
  }
}

class _Marca extends StatelessWidget {
  const _Marca({this.compacta = false});

  final bool compacta;

  @override
  Widget build(BuildContext context) {
    return Container(
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: compacta
              ? [verdeMotoStock, verdeMotoStock]
              : [const Color(0xFF0E3B20), const Color(0xFF1B6B3A)],
        ),
        borderRadius: compacta ? BorderRadius.circular(16) : null,
      ),
      padding: EdgeInsets.all(compacta ? 24 : 56),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          Row(
            children: [
              const Icon(
                Icons.two_wheeler,
                color: Colors.white,
                size: 34,
              ),
              const SizedBox(width: 12),
              Text(
                'MotoStock',
                style: TextStyle(
                  color: Colors.white,
                  fontSize: compacta ? 26 : 36,
                  fontWeight: FontWeight.w800,
                  letterSpacing: 0.5,
                ),
              ),
            ],
          ),
          SizedBox(height: compacta ? 12 : 28),
          Text(
            'Inventario y punto de venta para tu tienda de repuestos.',
            style: TextStyle(
              color: Colors.white.withValues(alpha: 0.86),
              fontSize: compacta ? 14 : 18,
              height: 1.45,
            ),
          ),
          if (!compacta) ...[
            const SizedBox(height: 40),
            _Punto(
              icono: Icons.point_of_sale,
              texto: 'Ventas con efectivo, Yape y Plin en un solo flujo.',
            ),
            _Punto(
              icono: Icons.inventory_2_outlined,
              texto: 'Stock por movimientos, con códigos y etiquetas.',
            ),
            _Punto(
              icono: Icons.sync,
              texto: 'Una sola autoridad comercial entre PC y móvil.',
            ),
          ],
        ],
      ),
    );
  }
}

class _Punto extends StatelessWidget {
  const _Punto({required this.icono, required this.texto});

  final IconData icono;
  final String texto;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 18),
      child: Row(
        children: [
          Container(
            padding: const EdgeInsets.all(8),
            decoration: BoxDecoration(
              color: Colors.white.withValues(alpha: 0.12),
              borderRadius: BorderRadius.circular(8),
            ),
            child: Icon(icono, color: Colors.white, size: 20),
          ),
          const SizedBox(width: 14),
          Expanded(
            child: Text(
              texto,
              style: TextStyle(
                color: Colors.white.withValues(alpha: 0.9),
                fontSize: 15,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _Formulario extends StatelessWidget {
  const _Formulario({
    required this.estado,
    required this.formulario,
    required this.usuario,
    required this.password,
    required this.equipo,
    required this.url,
    required this.verPassword,
    required this.mostrarAvanzado,
    required this.alCambiarVerPassword,
    required this.alCambiarAvanzado,
    required this.alEntrar,
  });

  final AppState estado;
  final GlobalKey<FormState> formulario;
  final TextEditingController usuario;
  final TextEditingController password;
  final TextEditingController equipo;
  final TextEditingController url;
  final bool verPassword;
  final bool mostrarAvanzado;
  final VoidCallback alCambiarVerPassword;
  final VoidCallback alCambiarAvanzado;
  final Future<void> Function() alEntrar;

  @override
  Widget build(BuildContext context) {
    return Form(
      key: formulario,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        mainAxisSize: MainAxisSize.min,
        children: [
          Text(
            'Iniciar sesión',
            style: Theme.of(context).textTheme.headlineSmall?.copyWith(
              fontWeight: FontWeight.w800,
            ),
          ),
          const SizedBox(height: 6),
          const Text(
            'Ingresa con la cuenta del propietario de la tienda.',
            style: TextStyle(color: textoSuave),
          ),
          const SizedBox(height: 24),
          TextFormField(
            controller: usuario,
            enabled: !estado.cargando,
            autofocus: true,
            decoration: const InputDecoration(
              labelText: 'Usuario',
              prefixIcon: Icon(Icons.person_outline),
            ),
            validator: (valor) =>
                (valor == null || valor.trim().isEmpty)
                ? 'Escribe tu usuario'
                : null,
          ),
          const SizedBox(height: 14),
          TextFormField(
            controller: password,
            enabled: !estado.cargando,
            obscureText: !verPassword,
            onFieldSubmitted: (_) => alEntrar(),
            decoration: InputDecoration(
              labelText: 'Contraseña',
              prefixIcon: const Icon(Icons.lock_outline),
              suffixIcon: IconButton(
                tooltip: verPassword ? 'Ocultar' : 'Mostrar',
                onPressed: alCambiarVerPassword,
                icon: Icon(
                  verPassword
                      ? Icons.visibility_off_outlined
                      : Icons.visibility_outlined,
                ),
              ),
            ),
            validator: (valor) => (valor == null || valor.isEmpty)
                ? 'Escribe tu contraseña'
                : null,
          ),
          const SizedBox(height: 14),
          TextFormField(
            controller: equipo,
            enabled: !estado.cargando,
            decoration: const InputDecoration(
              labelText: 'Nombre de esta PC',
              prefixIcon: Icon(Icons.computer_outlined),
            ),
            validator: (valor) =>
                (valor == null || valor.trim().isEmpty)
                ? 'Identifica esta PC'
                : null,
          ),
          const SizedBox(height: 10),
          TextButton.icon(
            onPressed: alCambiarAvanzado,
            icon: Icon(
              mostrarAvanzado ? Icons.expand_less : Icons.expand_more,
            ),
            label: const Text('Configuración de conexión'),
          ),
          if (mostrarAvanzado) ...[
            const SizedBox(height: 6),
            TextFormField(
              controller: url,
              enabled: !estado.cargando,
              decoration: const InputDecoration(
                labelText: 'URL de la API',
                prefixIcon: Icon(Icons.link),
                helperText: 'Debe terminar en /api/v1',
              ),
              validator: (valor) {
                final texto = valor?.trim() ?? '';
                if (!texto.startsWith('http')) {
                  return 'Usa una URL http(s) válida';
                }
                if (!texto.endsWith('/api/v1')) {
                  return 'La URL debe terminar en /api/v1';
                }
                return null;
              },
            ),
          ],
          if (estado.aviso != null) ...[
            const SizedBox(height: 4),
            Aviso(texto: estado.aviso!),
            const SizedBox(height: 12),
          ],
          if (estado.error != null) ...[
            const SizedBox(height: 16),
            Aviso(texto: estado.error!, esError: true),
          ],
          const SizedBox(height: 22),
          FilledButton.icon(
            onPressed: estado.cargando ? null : alEntrar,
            icon: estado.cargando
                ? const SizedBox(
                    width: 18,
                    height: 18,
                    child: CircularProgressIndicator(
                      strokeWidth: 2.4,
                      color: Colors.white,
                    ),
                  )
                : const Icon(Icons.login),
            label: Text(estado.cargando ? 'Ingresando…' : 'Ingresar'),
          ),
          const SizedBox(height: 18),
          const Text(
            'La primera PC que ingresa recibe el control comercial. '
            'Para cerrar sesión deberás transferirlo al móvil.',
            style: TextStyle(fontSize: 12, color: textoSuave, height: 1.4),
          ),
        ],
      ),
    );
  }
}
