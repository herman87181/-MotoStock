import 'package:material_ui/material_ui.dart';

import '../api/models.dart';
import '../state/app_state.dart';
import '../theme.dart';
import '../utils/archivos.dart';
import '../widgets/comunes.dart';
import 'codigos_dialog.dart';

class PantallaCatalogo extends StatefulWidget {
  const PantallaCatalogo({super.key, required this.state});

  final AppState state;

  @override
  State<PantallaCatalogo> createState() => _PantallaCatalogoState();
}

class _PantallaCatalogoState extends State<PantallaCatalogo> {
  final _busqueda = TextEditingController();
  List<Producto> _productos = const [];
  List<Categoria> _categorias = const [];
  String? _categoriaId;
  bool? _activo = true;
  bool _cargando = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _cargar();
  }

  @override
  void dispose() {
    _busqueda.dispose();
    super.dispose();
  }

  Future<void> _cargar() async {
    setState(() {
      _cargando = true;
      _error = null;
    });
    try {
      final categorias = await widget.state.servicio.categorias();
      final productos = await widget.state.servicio.productos(
        buscar: _busqueda.text.trim().isEmpty ? null : _busqueda.text.trim(),
        categoriaId: _categoriaId,
        activo: _activo,
      );
      if (!mounted) return;
      setState(() {
        _categorias = categorias;
        _productos = productos;
        _cargando = false;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _error = mensajeDeError(error);
        _cargando = false;
      });
    }
  }

  String _nombreCategoria(String id) {
    for (final categoria in _categorias) {
      if (categoria.id == id) return categoria.nombre;
    }
    return '—';
  }

  Future<void> _nuevoProducto() async {
    if (_categorias.isEmpty) {
      mostrarSnack(context, 'Primero crea una categoría.', error: true);
      return;
    }
    final creado = await showDialog<bool>(
      context: context,
      builder: (contexto) =>
          _DialogoProducto(state: widget.state, categorias: _categorias),
    );
    if (creado == true) await _cargar();
  }

  Future<void> _editarProducto(Producto producto) async {
    final guardado = await showDialog<bool>(
      context: context,
      builder: (contexto) => _DialogoProducto(
        state: widget.state,
        categorias: _categorias,
        producto: producto,
      ),
    );
    if (guardado == true) await _cargar();
  }

  Future<void> _nuevaCategoria() async {
    final creada = await showDialog<bool>(
      context: context,
      builder: (contexto) => _DialogoCategoria(state: widget.state),
    );
    if (creada == true) await _cargar();
  }

  Future<void> _cambiarEstado(Producto producto) async {
    final desactivar = producto.activo;
    final ok = await confirmar(
      context,
      titulo: desactivar ? 'Desactivar producto' : 'Activar producto',
      mensaje: desactivar
          ? 'El producto dejará de aparecer en ventas. Su historial se conserva.'
          : 'El producto volverá a estar disponible para ventas.',
      accion: desactivar ? 'Desactivar' : 'Activar',
    );
    if (!ok) return;
    try {
      if (desactivar) {
        await widget.state.servicio.desactivarProducto(producto);
      } else {
        await widget.state.servicio.activarProducto(producto);
      }
      await _cargar();
      if (mounted) mostrarSnack(context, 'Producto actualizado.');
    } catch (error) {
      if (mounted) mostrarSnack(context, mensajeDeError(error), error: true);
    }
  }

  Future<void> _codigos(Producto producto) async {
    final cambio = await showDialog<bool>(
      context: context,
      builder: (contexto) =>
          DialogoCodigos(state: widget.state, producto: producto),
    );
    if (cambio == true) await _cargar();
  }

  Future<void> _etiquetas(Producto producto) async {
    final codigos = producto.codigos.where((c) => c.activo).toList();
    if (codigos.isEmpty) {
      mostrarSnack(
        context,
        'El producto no tiene códigos activos.',
        error: true,
      );
      return;
    }
    final resultado = await showDialog<int>(
      context: context,
      builder: (contexto) =>
          _DialogoEtiquetas(producto: producto, codigos: codigos),
    );
    if (resultado == null || resultado <= 0) return;
    try {
      final codigo = codigos.first;
      final bytes = await widget.state.servicio.etiquetasPdf(
        productoId: producto.id,
        codigoId: codigo.id,
        cantidad: resultado,
      );
      final ruta = await guardarBytes(
        'etiquetas-${producto.codigoInterno}.pdf',
        bytes,
      );
      if (mounted) {
        mostrarSnack(context, 'Etiquetas guardadas en $ruta');
      }
    } catch (error) {
      if (mounted) mostrarSnack(context, mensajeDeError(error), error: true);
    }
  }

  @override
  Widget build(BuildContext context) {
    final estado = widget.state;
    return SingleChildScrollView(
      padding: const EdgeInsets.all(20),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      'Catálogo',
                      style: Theme.of(context).textTheme.headlineSmall
                          ?.copyWith(fontWeight: FontWeight.w800),
                    ),
                    const Text(
                      'Productos, precios y códigos de barras.',
                      style: TextStyle(color: textoSuave),
                    ),
                  ],
                ),
              ),
              if (estado.tieneAutoridad) ...[
                OutlinedButton.icon(
                  onPressed: _nuevaCategoria,
                  icon: const Icon(Icons.category_outlined),
                  label: const Text('Nueva categoría'),
                ),
                const SizedBox(width: 10),
                FilledButton.icon(
                  onPressed: _nuevoProducto,
                  icon: const Icon(Icons.add),
                  label: const Text('Nuevo producto'),
                ),
              ],
            ],
          ),
          const SizedBox(height: 16),
          Tarjeta(
            child: Wrap(
              spacing: 12,
              runSpacing: 12,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                SizedBox(
                  width: 300,
                  child: TextField(
                    controller: _busqueda,
                    onSubmitted: (_) => _cargar(),
                    decoration: const InputDecoration(
                      labelText: 'Buscar producto',
                      prefixIcon: Icon(Icons.search),
                    ),
                  ),
                ),
                SizedBox(
                  width: 220,
                  child: DropdownButtonFormField<String?>(
                    initialValue: _categoriaId,
                    decoration: const InputDecoration(labelText: 'Categoría'),
                    items: [
                      const DropdownMenuItem<String?>(
                        value: null,
                        child: Text('Todas'),
                      ),
                      for (final categoria in _categorias)
                        DropdownMenuItem<String?>(
                          value: categoria.id,
                          child: Text(categoria.nombre),
                        ),
                    ],
                    onChanged: (valor) {
                      setState(() => _categoriaId = valor);
                      _cargar();
                    },
                  ),
                ),
                SegmentedButton<bool?>(
                  segments: const [
                    ButtonSegment(value: true, label: Text('Activos')),
                    ButtonSegment(value: false, label: Text('Inactivos')),
                    ButtonSegment(value: null, label: Text('Todos')),
                  ],
                  selected: {_activo},
                  onSelectionChanged: (valor) {
                    setState(() => _activo = valor.first);
                    _cargar();
                  },
                ),
                FilledButton.tonalIcon(
                  onPressed: _cargar,
                  icon: const Icon(Icons.refresh),
                  label: const Text('Buscar'),
                ),
              ],
            ),
          ),
          const SizedBox(height: 16),
          if (_cargando)
            const Cargando(mensaje: 'Cargando catálogo…')
          else if (_error != null)
            MensajeVacio(
              titulo: 'No se pudo cargar el catálogo',
              detalle: _error,
              icono: Icons.cloud_off,
              accion: FilledButton.icon(
                onPressed: _cargar,
                icon: const Icon(Icons.refresh),
                label: const Text('Reintentar'),
              ),
            )
          else if (_productos.isEmpty)
            const Tarjeta(
              child: MensajeVacio(
                titulo: 'Sin productos',
                detalle: 'Crea una categoría y luego tu primer producto.',
                icono: Icons.inventory_2_outlined,
              ),
            )
          else
            Tarjeta(
              child: Column(
                children: [
                  _CabeceraTabla(),
                  for (final producto in _productos) ...[
                    const Divider(height: 1),
                    _FilaProducto(
                      producto: producto,
                      categoria: _nombreCategoria(producto.categoriaId),
                      autoridad: estado.tieneAutoridad,
                      alEditar: () => _editarProducto(producto),
                      alCambiarEstado: () => _cambiarEstado(producto),
                      alEtiquetas: () => _etiquetas(producto),
                      alCodigos: () => _codigos(producto),
                    ),
                  ],
                ],
              ),
            ),
        ],
      ),
    );
  }
}

class _CabeceraTabla extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    const estilo = TextStyle(
      fontSize: 12,
      color: textoSuave,
      fontWeight: FontWeight.w600,
    );
    return const Padding(
      padding: EdgeInsets.symmetric(vertical: 8, horizontal: 4),
      child: Row(
        children: [
          Expanded(flex: 4, child: Text('Producto', style: estilo)),
          Expanded(flex: 2, child: Text('Categoría', style: estilo)),
          SizedBox(
            width: 110,
            child: Text('Precio', style: estilo, textAlign: TextAlign.right),
          ),
          SizedBox(
            width: 90,
            child: Text('Stock', style: estilo, textAlign: TextAlign.right),
          ),
          SizedBox(
            width: 100,
            child: Text('Estado', style: estilo, textAlign: TextAlign.center),
          ),
          SizedBox(width: 190),
        ],
      ),
    );
  }
}

class _FilaProducto extends StatelessWidget {
  const _FilaProducto({
    required this.producto,
    required this.categoria,
    required this.autoridad,
    required this.alEditar,
    required this.alCambiarEstado,
    required this.alEtiquetas,
    required this.alCodigos,
  });

  final Producto producto;
  final String categoria;
  final bool autoridad;
  final VoidCallback alEditar;
  final VoidCallback alCambiarEstado;
  final VoidCallback alEtiquetas;
  final VoidCallback alCodigos;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 4),
      child: Row(
        children: [
          Expanded(
            flex: 4,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  producto.nombre,
                  style: const TextStyle(fontWeight: FontWeight.w600),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                ),
                Text(
                  '${producto.codigoInterno}'
                  '${producto.marca != null ? ' · ${producto.marca}' : ''}',
                  style: const TextStyle(fontSize: 11, color: textoSuave),
                ),
              ],
            ),
          ),
          Expanded(flex: 2, child: Text(categoria)),
          SizedBox(
            width: 110,
            child: Text(
              soles(producto.precioVentaCentimos),
              textAlign: TextAlign.right,
              style: const TextStyle(fontWeight: FontWeight.w600),
            ),
          ),
          SizedBox(
            width: 90,
            child: Text(
              '${producto.stockActual}',
              textAlign: TextAlign.right,
              style: TextStyle(
                fontWeight: FontWeight.w700,
                color: producto.stockBajo
                    ? const Color(0xFF9B1C1C)
                    : const Color(0xFF1B241C),
              ),
            ),
          ),
          SizedBox(
            width: 100,
            child: Center(
              child: EtiquetaEstado(
                texto: producto.activo ? 'Activo' : 'Inactivo',
                color: producto.activo
                    ? verdeMotoStock
                    : const Color(0xFF6B7280),
              ),
            ),
          ),
          SizedBox(
            width: 190,
            child: Row(
              mainAxisAlignment: MainAxisAlignment.end,
              children: [
                IconButton(
                  tooltip: 'Códigos de barras',
                  onPressed: alCodigos,
                  icon: const Icon(Icons.qr_code_2, size: 19),
                ),
                IconButton(
                  tooltip: 'Etiquetas',
                  onPressed: alEtiquetas,
                  icon: const Icon(Icons.print_outlined, size: 19),
                ),
                IconButton(
                  tooltip: 'Editar',
                  onPressed: autoridad ? alEditar : null,
                  icon: const Icon(Icons.edit_outlined, size: 19),
                ),
                IconButton(
                  tooltip: producto.activo ? 'Desactivar' : 'Activar',
                  onPressed: autoridad ? alCambiarEstado : null,
                  icon: Icon(
                    producto.activo
                        ? Icons.visibility_off_outlined
                        : Icons.visibility_outlined,
                    size: 19,
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _DialogoProducto extends StatefulWidget {
  const _DialogoProducto({
    required this.state,
    required this.categorias,
    this.producto,
  });

  final AppState state;
  final List<Categoria> categorias;
  final Producto? producto;

  @override
  State<_DialogoProducto> createState() => _DialogoProductoState();
}

class _DialogoProductoState extends State<_DialogoProducto> {
  final _formulario = GlobalKey<FormState>();
  late final TextEditingController _nombre;
  late final TextEditingController _marca;
  late final TextEditingController _parte;
  late final TextEditingController _descripcion;
  late final TextEditingController _precio;
  late final TextEditingController _stock;
  late final TextEditingController _minimo;
  late String _categoriaId;
  bool _guardando = false;
  String? _error;

  bool get _edicion => widget.producto != null;

  @override
  void initState() {
    super.initState();
    final producto = widget.producto;
    _nombre = TextEditingController(text: producto?.nombre ?? '');
    _marca = TextEditingController(text: producto?.marca ?? '');
    _parte = TextEditingController(text: producto?.numeroParte ?? '');
    _descripcion = TextEditingController(text: producto?.descripcion ?? '');
    _precio = TextEditingController(
      text: producto == null ? '' : solesEditable(producto.precioVentaCentimos),
    );
    _stock = TextEditingController(text: '0');
    _minimo = TextEditingController(
      text: producto?.stockMinimo?.toString() ?? '',
    );
    _categoriaId = producto?.categoriaId ?? widget.categorias.first.id;
  }

  @override
  void dispose() {
    _nombre.dispose();
    _marca.dispose();
    _parte.dispose();
    _descripcion.dispose();
    _precio.dispose();
    _stock.dispose();
    _minimo.dispose();
    super.dispose();
  }

  Future<void> _guardar() async {
    if (!_formulario.currentState!.validate()) return;
    final precio = centimosDesdeTexto(_precio.text);
    if (precio == null || precio <= 0) {
      setState(() => _error = 'Escribe un precio válido.');
      return;
    }
    setState(() {
      _guardando = true;
      _error = null;
    });
    try {
      if (_edicion) {
        await widget.state.servicio.editarProducto(
          producto: widget.producto!,
          nombre: _nombre.text.trim(),
          precioCentimos: precio,
          marca: _marca.text.trim().isEmpty ? null : _marca.text.trim(),
          numeroParte: _parte.text.trim().isEmpty ? null : _parte.text.trim(),
          descripcion: _descripcion.text.trim().isEmpty
              ? null
              : _descripcion.text.trim(),
          stockMinimo: _minimo.text.trim().isEmpty
              ? null
              : int.tryParse(_minimo.text.trim()),
        );
      } else {
        await widget.state.servicio.crearProducto(
          categoriaId: _categoriaId,
          nombre: _nombre.text.trim(),
          precioCentimos: precio,
          stockInicial: int.tryParse(_stock.text.trim()) ?? 0,
          marca: _marca.text.trim().isEmpty ? null : _marca.text.trim(),
          numeroParte: _parte.text.trim().isEmpty ? null : _parte.text.trim(),
          descripcion: _descripcion.text.trim().isEmpty
              ? null
              : _descripcion.text.trim(),
          stockMinimo: _minimo.text.trim().isEmpty
              ? null
              : int.tryParse(_minimo.text.trim()),
        );
      }
      if (mounted) Navigator.of(context).pop(true);
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _error = mensajeDeError(error);
        _guardando = false;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: Text(_edicion ? 'Editar producto' : 'Nuevo producto'),
      content: SizedBox(
        width: 520,
        child: Form(
          key: _formulario,
          child: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                TextFormField(
                  controller: _nombre,
                  decoration: const InputDecoration(labelText: 'Nombre *'),
                  validator: (valor) => (valor == null || valor.trim().isEmpty)
                      ? 'Escribe el nombre'
                      : null,
                ),
                const SizedBox(height: 12),
                DropdownButtonFormField<String>(
                  initialValue: _categoriaId,
                  decoration: const InputDecoration(labelText: 'Categoría *'),
                  items: [
                    for (final categoria in widget.categorias)
                      DropdownMenuItem(
                        value: categoria.id,
                        child: Text(categoria.nombre),
                      ),
                  ],
                  onChanged: _edicion
                      ? null
                      : (valor) {
                          if (valor != null) {
                            setState(() => _categoriaId = valor);
                          }
                        },
                ),
                const SizedBox(height: 12),
                Row(
                  children: [
                    Expanded(
                      child: TextFormField(
                        controller: _marca,
                        decoration: const InputDecoration(labelText: 'Marca'),
                      ),
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: TextFormField(
                        controller: _parte,
                        decoration: const InputDecoration(
                          labelText: 'N.º de parte',
                        ),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 12),
                TextFormField(
                  controller: _descripcion,
                  maxLines: 2,
                  decoration: const InputDecoration(labelText: 'Descripción'),
                ),
                const SizedBox(height: 12),
                Row(
                  children: [
                    Expanded(
                      child: TextFormField(
                        controller: _precio,
                        keyboardType: const TextInputType.numberWithOptions(
                          decimal: true,
                        ),
                        decoration: const InputDecoration(
                          labelText: 'Precio de venta (S/) *',
                          prefixIcon: Icon(Icons.sell_outlined),
                        ),
                        validator: (valor) {
                          final centimos = centimosDesdeTexto(valor ?? '');
                          if (centimos == null || centimos <= 0) {
                            return 'Precio inválido';
                          }
                          return null;
                        },
                      ),
                    ),
                    const SizedBox(width: 12),
                    if (!_edicion)
                      Expanded(
                        child: TextFormField(
                          controller: _stock,
                          keyboardType: TextInputType.number,
                          decoration: const InputDecoration(
                            labelText: 'Stock inicial',
                          ),
                          validator: (valor) {
                            final numero = int.tryParse(valor ?? '');
                            if (numero == null || numero < 0) {
                              return 'Cantidad inválida';
                            }
                            return null;
                          },
                        ),
                      )
                    else
                      Expanded(
                        child: TextFormField(
                          controller: _minimo,
                          keyboardType: TextInputType.number,
                          decoration: const InputDecoration(
                            labelText: 'Stock mínimo',
                          ),
                        ),
                      ),
                  ],
                ),
                if (!_edicion) ...[
                  const SizedBox(height: 12),
                  TextFormField(
                    controller: _minimo,
                    keyboardType: TextInputType.number,
                    decoration: const InputDecoration(
                      labelText: 'Stock mínimo (alerta)',
                    ),
                  ),
                ],
                if (_error != null) ...[
                  const SizedBox(height: 12),
                  Aviso(texto: _error!, esError: true),
                ],
                const SizedBox(height: 6),
                const Text(
                  'El stock inicial se registra como movimiento. '
                  'Los precios se guardan en céntimos, sin decimales flotantes.',
                  style: TextStyle(fontSize: 11, color: textoSuave),
                ),
              ],
            ),
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: _guardando ? null : () => Navigator.of(context).pop(),
          child: const Text('Cancelar'),
        ),
        FilledButton(
          onPressed: _guardando ? null : _guardar,
          child: Text(_guardando ? 'Guardando…' : 'Guardar'),
        ),
      ],
    );
  }
}

class _DialogoCategoria extends StatefulWidget {
  const _DialogoCategoria({required this.state});

  final AppState state;

  @override
  State<_DialogoCategoria> createState() => _DialogoCategoriaState();
}

class _DialogoCategoriaState extends State<_DialogoCategoria> {
  final _nombre = TextEditingController();
  bool _guardando = false;
  String? _error;

  @override
  void dispose() {
    _nombre.dispose();
    super.dispose();
  }

  Future<void> _guardar() async {
    if (_nombre.text.trim().isEmpty) {
      setState(() => _error = 'Escribe el nombre de la categoría.');
      return;
    }
    setState(() {
      _guardando = true;
      _error = null;
    });
    try {
      await widget.state.servicio.crearCategoria(_nombre.text.trim());
      if (mounted) Navigator.of(context).pop(true);
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _error = mensajeDeError(error);
        _guardando = false;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: const Text('Nueva categoría'),
      content: SizedBox(
        width: 360,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            TextField(
              controller: _nombre,
              autofocus: true,
              decoration: const InputDecoration(labelText: 'Nombre *'),
            ),
            if (_error != null) ...[
              const SizedBox(height: 12),
              Aviso(texto: _error!, esError: true),
            ],
          ],
        ),
      ),
      actions: [
        TextButton(
          onPressed: _guardando ? null : () => Navigator.of(context).pop(),
          child: const Text('Cancelar'),
        ),
        FilledButton(
          onPressed: _guardando ? null : _guardar,
          child: Text(_guardando ? 'Guardando…' : 'Crear'),
        ),
      ],
    );
  }
}

class _DialogoEtiquetas extends StatefulWidget {
  const _DialogoEtiquetas({required this.producto, required this.codigos});

  final Producto producto;
  final List<Codigo> codigos;

  @override
  State<_DialogoEtiquetas> createState() => _DialogoEtiquetasState();
}

class _DialogoEtiquetasState extends State<_DialogoEtiquetas> {
  int _cantidad = 4;

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: const Text('Etiquetas'),
      content: SizedBox(
        width: 360,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(widget.producto.nombre),
            Text(
              'Código ${widget.codigos.first.codigo} '
              '(${widget.codigos.first.formato})',
              style: const TextStyle(fontSize: 12, color: textoSuave),
            ),
            const SizedBox(height: 16),
            TextFormField(
              initialValue: '4',
              keyboardType: TextInputType.number,
              decoration: const InputDecoration(
                labelText: 'Cantidad de etiquetas',
              ),
              onChanged: (valor) =>
                  setState(() => _cantidad = int.tryParse(valor) ?? 0),
            ),
            const SizedBox(height: 8),
            const Text(
              'La etiqueta usa el precio vigente al generar el PDF. '
              'Se abre en hoja A4, a escala 100 %.',
              style: TextStyle(fontSize: 11, color: textoSuave),
            ),
          ],
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: const Text('Cancelar'),
        ),
        FilledButton.icon(
          onPressed: _cantidad > 0 && _cantidad <= 500
              ? () => Navigator.of(context).pop(_cantidad)
              : null,
          icon: const Icon(Icons.picture_as_pdf_outlined),
          label: const Text('Generar PDF'),
        ),
      ],
    );
  }
}
