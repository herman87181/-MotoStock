import 'package:material_ui/material_ui.dart';

import '../api/api_exception.dart';
import '../api/models.dart';
import '../state/app_state.dart';
import '../theme.dart';
import '../widgets/comunes.dart';

class _LineaEntrada {
  _LineaEntrada(this.producto) : cantidad = TextEditingController(text: '1');

  final Producto producto;
  final TextEditingController cantidad;
}

/// Entrada de mercadería con varios productos en una sola operación.
/// Devuelve true si se registró.
class DialogoEntrada extends StatefulWidget {
  const DialogoEntrada({super.key, required this.state});

  final AppState state;

  @override
  State<DialogoEntrada> createState() => _DialogoEntradaState();
}

class _DialogoEntradaState extends State<DialogoEntrada> {
  final _buscar = TextEditingController();
  final _proveedor = TextEditingController();
  final _motivo = TextEditingController();
  final List<_LineaEntrada> _lineas = [];
  List<Producto> _resultados = const [];
  bool _enviando = false;
  String? _error;

  @override
  void dispose() {
    _buscar.dispose();
    _proveedor.dispose();
    _motivo.dispose();
    for (final linea in _lineas) {
      linea.cantidad.dispose();
    }
    super.dispose();
  }

  void _agregar(Producto producto) {
    setState(() {
      _resultados = const [];
      _buscar.clear();
      for (final linea in _lineas) {
        if (linea.producto.id == producto.id) {
          final actual = int.tryParse(linea.cantidad.text) ?? 0;
          linea.cantidad.text = '${actual + 1}';
          return;
        }
      }
      _lineas.add(_LineaEntrada(producto));
    });
  }

  Future<void> _buscarProducto() async {
    final texto = _buscar.text.trim();
    if (texto.isEmpty) return;
    setState(() => _error = null);
    try {
      try {
        final producto = await widget.state.servicio.buscarCodigo(texto);
        if (producto != null) {
          _agregar(producto);
          return;
        }
      } on ApiException catch (error) {
        if (error.codigo != 'CODIGO_DESCONOCIDO' && error.status != 404) {
          rethrow;
        }
      }
      final lista = await widget.state.servicio.productos(
        buscar: texto,
        activo: true,
      );
      if (!mounted) return;
      if (lista.length == 1) {
        _agregar(lista.single);
      } else {
        setState(() {
          _resultados = lista;
          if (lista.isEmpty) _error = 'Sin resultados para "$texto".';
        });
      }
    } catch (error) {
      if (mounted) setState(() => _error = mensajeDeError(error));
    }
  }

  Future<void> _registrar() async {
    if (_lineas.isEmpty) {
      setState(() => _error = 'Agrega al menos un producto.');
      return;
    }
    final lineas = <({String productoId, int cantidad})>[];
    for (final linea in _lineas) {
      final cantidad = int.tryParse(linea.cantidad.text.trim());
      if (cantidad == null || cantidad <= 0 || cantidad > 1000000) {
        setState(
          () => _error =
              '${linea.producto.nombre}: la cantidad debe ser un entero positivo.',
        );
        return;
      }
      lineas.add((productoId: linea.producto.id, cantidad: cantidad));
    }
    setState(() {
      _enviando = true;
      _error = null;
    });
    try {
      String? texto(TextEditingController c) =>
          c.text.trim().isEmpty ? null : c.text.trim();
      await widget.state.servicio.registrarEntradaVarios(
        lineas: lineas,
        proveedor: texto(_proveedor),
        motivo: texto(_motivo),
      );
      if (mounted) Navigator.of(context).pop(true);
    } catch (error) {
      if (mounted) {
        setState(() {
          _error = mensajeDeError(error);
          _enviando = false;
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: const Text('Entrada de mercadería'),
      content: SizedBox(
        width: 620,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              TextField(
                controller: _buscar,
                autofocus: true,
                decoration: const InputDecoration(
                  prefixIcon: Icon(Icons.qr_code_scanner),
                  labelText: 'Escanea o busca por código o nombre',
                ),
                onSubmitted: (_) => _buscarProducto(),
              ),
              for (final producto in _resultados)
                ListTile(
                  dense: true,
                  title: Text(producto.nombre),
                  subtitle: Text(
                    '${producto.codigoInterno} · stock ${producto.stockActual}',
                  ),
                  trailing: const Icon(Icons.add),
                  onTap: () => _agregar(producto),
                ),
              const SizedBox(height: 12),
              if (_lineas.isEmpty)
                const Text(
                  'Aún no hay productos en esta entrada.',
                  style: TextStyle(color: textoSuave),
                ),
              for (final linea in _lineas)
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 4),
                  child: Row(
                    children: [
                      Expanded(
                        child: Text(
                          '${linea.producto.nombre} '
                          '(stock ${linea.producto.stockActual})',
                        ),
                      ),
                      SizedBox(
                        width: 90,
                        child: TextField(
                          controller: linea.cantidad,
                          keyboardType: TextInputType.number,
                          decoration: const InputDecoration(
                            labelText: 'Cantidad',
                            isDense: true,
                          ),
                        ),
                      ),
                      IconButton(
                        tooltip: 'Quitar',
                        onPressed: () => setState(() {
                          _lineas.remove(linea);
                          linea.cantidad.dispose();
                        }),
                        icon: const Icon(Icons.close),
                      ),
                    ],
                  ),
                ),
              const SizedBox(height: 12),
              TextField(
                controller: _proveedor,
                decoration: const InputDecoration(
                  labelText: 'Proveedor (opcional)',
                ),
              ),
              const SizedBox(height: 10),
              TextField(
                controller: _motivo,
                decoration: const InputDecoration(labelText: 'Nota (opcional)'),
              ),
              if (_error != null) ...[
                const SizedBox(height: 10),
                Aviso(texto: _error!, esError: true),
              ],
            ],
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: _enviando ? null : () => Navigator.of(context).pop(false),
          child: const Text('Cancelar'),
        ),
        FilledButton(
          onPressed: _enviando ? null : _registrar,
          child: Text(_enviando ? 'Registrando…' : 'Registrar entrada'),
        ),
      ],
    );
  }
}
