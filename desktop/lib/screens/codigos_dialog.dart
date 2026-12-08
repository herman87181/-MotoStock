import 'package:material_ui/material_ui.dart';

import '../api/models.dart';
import '../state/app_state.dart';
import '../theme.dart';
import '../utils/codigos.dart';
import '../widgets/comunes.dart';

/// Códigos de barras de un producto: ver, asociar uno existente y desactivar.
/// Devuelve true si hubo cambios.
class DialogoCodigos extends StatefulWidget {
  const DialogoCodigos({
    super.key,
    required this.state,
    required this.producto,
  });

  final AppState state;
  final Producto producto;

  @override
  State<DialogoCodigos> createState() => _DialogoCodigosState();
}

class _DialogoCodigosState extends State<DialogoCodigos> {
  final _codigo = TextEditingController();
  late Producto _producto = widget.producto;
  String _formato = 'EAN_13';
  bool _ocupado = false;
  bool _cambios = false;
  String? _error;

  @override
  void dispose() {
    _codigo.dispose();
    super.dispose();
  }

  Future<void> _recargar() async {
    _producto = await widget.state.servicio.producto(_producto.id);
    _cambios = true;
  }

  Future<void> _asociar() async {
    final codigo = limpiarTransporte(_codigo.text);
    final error = validarCodigo(codigo, _formato);
    if (error != null) {
      setState(() => _error = error);
      return;
    }
    setState(() {
      _ocupado = true;
      _error = null;
    });
    try {
      await widget.state.servicio.asociarCodigo(
        producto: _producto,
        codigo: codigo,
        formato: _formato,
      );
      await _recargar();
      _codigo.clear();
    } catch (error) {
      _error = mensajeDeError(error);
    }
    if (mounted) setState(() => _ocupado = false);
  }

  Future<void> _desactivar(Codigo codigo) async {
    setState(() {
      _ocupado = true;
      _error = null;
    });
    try {
      await widget.state.servicio.desactivarCodigo(codigo);
      await _recargar();
    } catch (error) {
      _error = mensajeDeError(error);
    }
    if (mounted) setState(() => _ocupado = false);
  }

  @override
  Widget build(BuildContext context) {
    final autoridad = widget.state.tieneAutoridad;
    final codigos = _producto.codigos;
    return AlertDialog(
      title: Text('Códigos de ${_producto.nombre}'),
      content: SizedBox(
        width: 520,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (codigos.isEmpty)
              const Text(
                'Sin códigos asociados.',
                style: TextStyle(color: textoSuave),
              ),
            for (final codigo in codigos)
              ListTile(
                dense: true,
                contentPadding: EdgeInsets.zero,
                title: Text(codigo.codigo),
                subtitle: Text(
                  '${codigo.formato} · ${codigo.activo ? 'Activo' : 'Inactivo'}',
                ),
                trailing: codigo.activo
                    ? TextButton(
                        onPressed: autoridad && !_ocupado
                            ? () => _desactivar(codigo)
                            : null,
                        child: const Text('Desactivar'),
                      )
                    : null,
              ),
            const Divider(height: 24),
            Row(
              children: [
                Expanded(
                  child: TextField(
                    controller: _codigo,
                    enabled: autoridad,
                    decoration: const InputDecoration(
                      labelText: 'Código de barras existente',
                    ),
                    onSubmitted: (_) => _asociar(),
                  ),
                ),
                const SizedBox(width: 10),
                DropdownButton<String>(
                  value: _formato,
                  items: [
                    for (final formato in formatosCodigo)
                      DropdownMenuItem(value: formato, child: Text(formato)),
                  ],
                  onChanged: autoridad
                      ? (valor) => setState(() => _formato = valor!)
                      : null,
                ),
              ],
            ),
            if (!autoridad) ...[
              const SizedBox(height: 10),
              const Aviso(
                texto:
                    'Solo el dispositivo con autoridad puede cambiar códigos.',
              ),
            ],
            if (_error != null) ...[
              const SizedBox(height: 10),
              Aviso(texto: _error!, esError: true),
            ],
          ],
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(_cambios),
          child: const Text('Cerrar'),
        ),
        FilledButton(
          onPressed: autoridad && !_ocupado ? _asociar : null,
          child: const Text('Asociar código'),
        ),
      ],
    );
  }
}
