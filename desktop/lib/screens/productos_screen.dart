import 'package:material_ui/material_ui.dart';

import '../datos/repositorio.dart';
import '../estado/app_estado.dart';
import '../modelos.dart';
import '../theme.dart';
import '../widgets/comunes.dart';

class PantallaProductos extends StatefulWidget {
  const PantallaProductos({
    super.key,
    required this.state,
    required this.alNavegar,
  });

  final AppState state;
  final void Function(int) alNavegar;

  @override
  State<PantallaProductos> createState() => _PantallaProductosState();
}

class _PantallaProductosState extends State<PantallaProductos> {
  final _busqueda = TextEditingController();
  List<Producto> _productos = const [];
  List<Categoria> _categorias = const [];
  String? _categoriaId;
  bool? _activo = true;
  bool _cargando = true;
  String? _error;

  Repositorio get _repo => widget.state.repositorio;

  List<Categoria> get _categoriasActivas =>
      _categorias.where((categoria) => categoria.activo).toList();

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
      final categorias = await _repo.categorias();
      final productos = await _repo.productos(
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

  Future<void> _nuevoProducto() async {
    if (_categoriasActivas.isEmpty) {
      mostrarSnack(
        context,
        'Primero crea o activa una categoría.',
        error: true,
      );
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

  Future<void> _cambiarEstado(Producto producto) async {
    final desactivar = producto.activo;
    final ok = await confirmar(
      context,
      titulo: desactivar ? 'Desactivar producto' : 'Activar producto',
      mensaje: desactivar
          ? 'El producto dejará de aparecer como activo. Su historial y su '
                'stock se conservan.'
          : 'El producto volverá a estar disponible en el inventario activo.',
      accion: desactivar ? 'Desactivar' : 'Activar',
    );
    if (!ok) return;
    try {
      await _repo.cambiarEstadoProducto(producto.id, activo: !desactivar);
      await _cargar();
      if (mounted) mostrarSnack(context, 'Producto actualizado.');
    } catch (error) {
      if (mounted) mostrarSnack(context, mensajeDeError(error), error: true);
    }
  }

  @override
  Widget build(BuildContext context) {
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
                      'Productos',
                      style: Theme.of(context).textTheme.headlineSmall
                          ?.copyWith(fontWeight: FontWeight.w800),
                    ),
                    const Text(
                      'Registra, edita y desactiva productos. El código interno '
                      'se genera automáticamente.',
                      style: TextStyle(color: textoSuave),
                    ),
                  ],
                ),
              ),
              FilledButton.icon(
                onPressed: _nuevoProducto,
                icon: const Icon(Icons.add),
                label: const Text('Nuevo producto'),
              ),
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
                      hintText: 'Nombre, código, marca o N.º de parte',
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
            const Cargando(mensaje: 'Cargando productos…')
          else if (_error != null)
            MensajeVacio(
              titulo: 'No se pudo cargar los productos',
              detalle: _error,
              icono: Icons.error_outline,
              accion: FilledButton.icon(
                onPressed: _cargar,
                icon: const Icon(Icons.refresh),
                label: const Text('Reintentar'),
              ),
            )
          else if (_categorias.isEmpty)
            Tarjeta(
              child: MensajeVacio(
                titulo: 'Aún no hay categorías',
                detalle: 'Crea una categoría para poder registrar productos.',
                icono: Icons.category_outlined,
                accion: FilledButton.icon(
                  onPressed: () => widget.alNavegar(2),
                  icon: const Icon(Icons.category_outlined),
                  label: const Text('Ir a categorías'),
                ),
              ),
            )
          else if (_productos.isEmpty)
            const Tarjeta(
              child: MensajeVacio(
                titulo: 'Sin productos para este filtro',
                detalle: 'Registra tu primer producto o cambia el filtro.',
                icono: Icons.inventory_2_outlined,
              ),
            )
          else
            Tarjeta(
              child: SingleChildScrollView(
                scrollDirection: Axis.horizontal,
                child: SizedBox(
                  width: 980,
                  child: Column(
                    children: [
                      const _CabeceraTabla(),
                      for (final producto in _productos) ...[
                        const Divider(height: 1),
                        _FilaProducto(
                          producto: producto,
                          alEditar: () => _editarProducto(producto),
                          alCambiarEstado: () => _cambiarEstado(producto),
                        ),
                      ],
                    ],
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}

class _CabeceraTabla extends StatelessWidget {
  const _CabeceraTabla();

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
            width: 120,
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
          SizedBox(width: 100),
        ],
      ),
    );
  }
}

class _FilaProducto extends StatelessWidget {
  const _FilaProducto({
    required this.producto,
    required this.alEditar,
    required this.alCambiarEstado,
  });

  final Producto producto;
  final VoidCallback alEditar;
  final VoidCallback alCambiarEstado;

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
          Expanded(flex: 2, child: Text(producto.categoriaNombre)),
          SizedBox(
            width: 120,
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
            width: 100,
            child: Row(
              mainAxisAlignment: MainAxisAlignment.end,
              children: [
                IconButton(
                  tooltip: 'Editar',
                  onPressed: alEditar,
                  icon: const Icon(Icons.edit_outlined, size: 19),
                ),
                IconButton(
                  tooltip: producto.activo ? 'Desactivar' : 'Activar',
                  onPressed: alCambiarEstado,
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
    _categoriaId = producto?.categoriaId ?? _primeraCategoriaActiva();
  }

  String _primeraCategoriaActiva() {
    for (final categoria in widget.categorias) {
      if (categoria.activo) return categoria.id;
    }
    return widget.categorias.first.id;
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
    final minimo = _minimo.text.trim().isEmpty
        ? null
        : int.tryParse(_minimo.text.trim());
    if (_minimo.text.trim().isNotEmpty && (minimo == null || minimo < 0)) {
      setState(() => _error = 'El stock mínimo debe ser un entero no negativo.');
      return;
    }
    setState(() {
      _guardando = true;
      _error = null;
    });
    final repo = widget.state.repositorio;
    try {
      if (_edicion) {
        await repo.editarProducto(
          id: widget.producto!.id,
          categoriaId: _categoriaId,
          nombre: _nombre.text,
          precioCentimos: precio,
          marca: _marca.text,
          numeroParte: _parte.text,
          descripcion: _descripcion.text,
          stockMinimo: minimo,
        );
      } else {
        final stockInicial = int.tryParse(_stock.text.trim());
        if (stockInicial == null || stockInicial < 0) {
          setState(() {
            _error = 'El stock inicial debe ser un entero no negativo.';
            _guardando = false;
          });
          return;
        }
        await repo.crearProducto(
          categoriaId: _categoriaId,
          nombre: _nombre.text,
          precioCentimos: precio,
          stockInicial: stockInicial,
          marca: _marca.text,
          numeroParte: _parte.text,
          descripcion: _descripcion.text,
          stockMinimo: minimo,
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
    final producto = widget.producto;
    return AlertDialog(
      title: Text(_edicion ? 'Editar producto' : 'Nuevo producto'),
      content: SizedBox(
        width: 540,
        child: Form(
          key: _formulario,
          child: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                if (_edicion)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: Row(
                      children: [
                        const Text(
                          'Código interno',
                          style: TextStyle(color: textoSuave, fontSize: 12),
                        ),
                        const SizedBox(width: 10),
                        EtiquetaEstado(texto: producto!.codigoInterno),
                        const Spacer(),
                        Text(
                          'Stock actual: ${producto.stockActual}',
                          style: const TextStyle(
                            fontSize: 12,
                            color: textoSuave,
                          ),
                        ),
                      ],
                    ),
                  ),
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
                        enabled: categoria.activo,
                        child: Text(
                          categoria.activo
                              ? categoria.nombre
                              : '${categoria.nombre} (inactiva)',
                        ),
                      ),
                  ],
                  onChanged: (valor) {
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
                const SizedBox(height: 8),
                const Text(
                  'El stock inicial se registra como movimiento. Los importes '
                  'se guardan en céntimos enteros.',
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
