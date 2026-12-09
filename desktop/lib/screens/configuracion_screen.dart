import 'package:file_selector/file_selector.dart';
import 'package:material_ui/material_ui.dart';
import 'package:intl/intl.dart';

import '../estado/app_estado.dart';
import '../theme.dart';
import '../widgets/comunes.dart';

class PantallaConfiguracion extends StatefulWidget {
  const PantallaConfiguracion({super.key, required this.state});

  final AppState state;

  @override
  State<PantallaConfiguracion> createState() => _PantallaConfiguracionState();
}

class _PantallaConfiguracionState extends State<PantallaConfiguracion> {
  final _nombre = TextEditingController();
  bool _guardandoNombre = false;
  bool _guardandoCopia = false;

  AppState get estado => widget.state;

  @override
  void initState() {
    super.initState();
    _nombre.text = estado.configuracion?.nombreNegocio ?? '';
  }

  @override
  void dispose() {
    _nombre.dispose();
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

  Future<void> _crearCopia() async {
    final fecha = DateFormat('yyyyMMdd-HHmm').format(DateTime.now());
    const grupo = XTypeGroup(
      label: 'Base de datos SQLite',
      extensions: ['db', 'sqlite'],
    );
    final ubicacion = await getSaveLocation(
      suggestedName: 'respaldo-motostock-$fecha.db',
      acceptedTypeGroups: const [grupo],
    );
    if (ubicacion == null || !mounted) return;
    setState(() => _guardandoCopia = true);
    try {
      final ruta = await estado.crearCopia(ubicacion.path);
      if (mounted) {
        mostrarSnack(context, 'Copia guardada en $ruta');
      }
    } catch (error) {
      if (mounted) mostrarSnack(context, mensajeDeError(error), error: true);
    } finally {
      if (mounted) setState(() => _guardandoCopia = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final configuracion = estado.configuracion;
    return SingleChildScrollView(
      padding: const EdgeInsets.all(20),
      child: Align(
        alignment: Alignment.topLeft,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 760),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(
                'Configuración',
                style: Theme.of(context).textTheme.headlineSmall
                    ?.copyWith(fontWeight: FontWeight.w800),
              ),
              const Text(
                'Datos del negocio y copia de seguridad local.',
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
                        helperText: 'Se muestra en la cabecera de la aplicación.',
                      ),
                    ),
                    const SizedBox(height: 8),
                    Align(
                      alignment: Alignment.centerLeft,
                      child: FilledButton(
                        onPressed: _guardandoNombre ? null : _guardarNombre,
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
                titulo: 'Copia de seguridad',
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    const Text(
                      'Guarda una copia consistente de la base de datos SQLite '
                      'en la ubicación que elijas. Se usa el mecanismo VACUUM INTO '
                      'y se verifica la integridad antes de entregar el archivo.',
                      style: TextStyle(color: textoSuave),
                    ),
                    const SizedBox(height: 14),
                    Align(
                      alignment: Alignment.centerLeft,
                      child: FilledButton.icon(
                        onPressed: _guardandoCopia ? null : _crearCopia,
                        icon: const Icon(Icons.save_alt_outlined),
                        label: Text(
                          _guardandoCopia
                              ? 'Creando copia…'
                              : 'Guardar copia de seguridad…',
                        ),
                      ),
                    ),
                    const SizedBox(height: 12),
                    const Aviso(
                      texto:
                          'Para restaurar: cierra la aplicación, reemplaza el '
                          'archivo de datos por la copia y elimina los archivos '
                          'motostock.db-wal y motostock.db-shm si existen. '
                          'El procedimiento completo está en docs/respaldo_restauracion.md.',
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 14),
              Tarjeta(
                titulo: 'Datos locales',
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text(
                      'Base de datos SQLite (archivo local):',
                      style: TextStyle(fontSize: 12, color: textoSuave),
                    ),
                    const SizedBox(height: 6),
                    SelectableText(
                      configuracion?.rutaBaseDatos ?? 'No disponible',
                      style: const TextStyle(
                        fontFamily: 'monospace',
                        fontSize: 12,
                      ),
                    ),
                    const SizedBox(height: 14),
                    const Row(
                      children: [
                        Icon(
                          Icons.cloud_off_outlined,
                          size: 18,
                          color: verdeMotoStock,
                        ),
                        SizedBox(width: 8),
                        Expanded(
                          child: Text(
                            'MotoStock Lite funciona sin internet. No envía '
                            'datos a ningún servicio externo.',
                            style: TextStyle(fontSize: 13),
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 14),
              Tarjeta(
                titulo: 'Acerca de',
                child: Wrap(
                  spacing: 28,
                  runSpacing: 12,
                  children: const [
                    Dato(etiqueta: 'Aplicación', valor: 'MotoStock Lite'),
                    Dato(etiqueta: 'Versión', valor: '1.0.0'),
                    Dato(etiqueta: 'Almacenamiento', valor: 'SQLite local'),
                    Dato(etiqueta: 'Moneda', valor: 'Soles (S/)'),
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
