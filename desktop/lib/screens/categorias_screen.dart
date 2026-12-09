import 'package:material_ui/material_ui.dart';

import '../datos/repositorio.dart';
import '../estado/app_estado.dart';
import '../modelos.dart';
import '../theme.dart';
import '../widgets/comunes.dart';

class PantallaCategorias extends StatefulWidget {
  const PantallaCategorias({super.key, required this.state});

  final AppState state;

  @override
  State<PantallaCategorias> createState() => _PantallaCategoriasState();
}

class _PantallaCategoriasState extends State<PantallaCategorias> {
  List<Categoria> _categorias = const [];
  bool _cargando = true;
  String? _error;

  Repositorio get _repo => widget.state.repositorio;

  @override
  void initState() {
    super.initState();
    _cargar();
  }

  Future<void> _cargar() async {
    setState(() {
      _cargando = true;
      _error = null;
    });
    try {
      final categorias = await _repo.categorias();
      if (!mounted) return;
      setState(() {
        _categorias = categorias;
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

  Future<void> _nuevaCategoria() async {
    final creada = await showDialog<bool>(
      context: context,
      builder: (contexto) => _DialogoCategoria(state: widget.state),
    );
    if (creada == true) await _cargar();
  }

  Future<void> _editarCategoria(Categoria categoria) async {
    final guardada = await showDialog<bool>(
      context: context,
      builder: (contexto) =>
          _DialogoCategoria(state: widget.state, categoria: categoria),
    );
    if (guardada == true) await _cargar();
  }

  Future<void> _cambiarEstado(Categoria categoria) async {
    final desactivar = categoria.activo;
    final ok = await confirmar(
      context,
      titulo: desactivar ? 'Desactivar categoría' : 'Activar categoría',
      mensaje: desactivar
          ? 'La categoría dejará de estar disponible para nuevos productos. '
                'No se puede desactivar mientras tenga productos activos.'
          : 'La categoría volverá a estar disponible.',
      accion: desactivar ? 'Desactivar' : 'Activar',
    );
    if (!ok) return;
    try {
      await _repo.cambiarEstadoCategoria(categoria.id, activo: !desactivar);
      await _cargar();
      if (mounted) mostrarSnack(context, 'Categoría actualizada.');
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
                      'Categorías',
                      style: Theme.of(context).textTheme.headlineSmall
                          ?.copyWith(fontWeight: FontWeight.w800),
                    ),
                    const Text(
                      'Organiza los productos. No se permiten nombres '
                      'duplicados ni desactivar categorías con productos activos.',
                      style: TextStyle(color: textoSuave),
                    ),
                  ],
                ),
              ),
              FilledButton.icon(
                onPressed: _nuevaCategoria,
                icon: const Icon(Icons.add),
                label: const Text('Nueva categoría'),
              ),
            ],
          ),
          const SizedBox(height: 16),
          if (_cargando)
            const Cargando(mensaje: 'Cargando categorías…')
          else if (_error != null)
            MensajeVacio(
              titulo: 'No se pudieron cargar las categorías',
              detalle: _error,
              icono: Icons.error_outline,
              accion: FilledButton.icon(
                onPressed: _cargar,
                icon: const Icon(Icons.refresh),
                label: const Text('Reintentar'),
              ),
            )
          else if (_categorias.isEmpty)
            const Tarjeta(
              child: MensajeVacio(
                titulo: 'Aún no hay categorías',
                detalle: 'Crea la primera categoría para registrar productos.',
                icono: Icons.category_outlined,
              ),
            )
          else
            Tarjeta(
              child: Column(
                children: [
                  const _CabeceraTabla(),
                  for (final categoria in _categorias) ...[
                    const Divider(height: 1),
                    _FilaCategoria(
                      categoria: categoria,
                      alEditar: () => _editarCategoria(categoria),
                      alCambiarEstado: () => _cambiarEstado(categoria),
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
          Expanded(flex: 4, child: Text('Categoría', style: estilo)),
          SizedBox(
            width: 170,
            child: Text('Productos activos', style: estilo),
          ),
          SizedBox(
            width: 130,
            child: Text('Total', style: estilo),
          ),
          SizedBox(
            width: 110,
            child: Text('Estado', style: estilo, textAlign: TextAlign.center),
          ),
          SizedBox(width: 100),
        ],
      ),
    );
  }
}

class _FilaCategoria extends StatelessWidget {
  const _FilaCategoria({
    required this.categoria,
    required this.alEditar,
    required this.alCambiarEstado,
  });

  final Categoria categoria;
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
                  categoria.nombre,
                  style: const TextStyle(fontWeight: FontWeight.w600),
                ),
                if (categoria.descripcion != null)
                  Text(
                    categoria.descripcion!,
                    style: const TextStyle(fontSize: 11, color: textoSuave),
                  ),
              ],
            ),
          ),
          SizedBox(
            width: 170,
            child: Text('${categoria.productosActivos}'),
          ),
          SizedBox(
            width: 130,
            child: Text('${categoria.productosTotales}'),
          ),
          SizedBox(
            width: 110,
            child: Center(
              child: EtiquetaEstado(
                texto: categoria.activo ? 'Activa' : 'Inactiva',
                color: categoria.activo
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
                  tooltip: categoria.activo ? 'Desactivar' : 'Activar',
                  onPressed: alCambiarEstado,
                  icon: Icon(
                    categoria.activo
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

class _DialogoCategoria extends StatefulWidget {
  const _DialogoCategoria({required this.state, this.categoria});

  final AppState state;
  final Categoria? categoria;

  @override
  State<_DialogoCategoria> createState() => _DialogoCategoriaState();
}

class _DialogoCategoriaState extends State<_DialogoCategoria> {
  late final TextEditingController _nombre;
  late final TextEditingController _descripcion;
  bool _guardando = false;
  String? _error;

  bool get _edicion => widget.categoria != null;

  @override
  void initState() {
    super.initState();
    _nombre = TextEditingController(text: widget.categoria?.nombre ?? '');
    _descripcion = TextEditingController(
      text: widget.categoria?.descripcion ?? '',
    );
  }

  @override
  void dispose() {
    _nombre.dispose();
    _descripcion.dispose();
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
    final repo = widget.state.repositorio;
    try {
      if (_edicion) {
        await repo.editarCategoria(
          id: widget.categoria!.id,
          nombre: _nombre.text,
          descripcion: _descripcion.text,
        );
      } else {
        await repo.crearCategoria(
          nombre: _nombre.text,
          descripcion: _descripcion.text,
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
      title: Text(_edicion ? 'Editar categoría' : 'Nueva categoría'),
      content: SizedBox(
        width: 400,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            TextField(
              controller: _nombre,
              autofocus: true,
              maxLength: 120,
              decoration: const InputDecoration(labelText: 'Nombre *'),
            ),
            const SizedBox(height: 8),
            TextField(
              controller: _descripcion,
              maxLines: 2,
              maxLength: 500,
              decoration: const InputDecoration(
                labelText: 'Descripción (opcional)',
              ),
            ),
            if (_error != null) ...[
              const SizedBox(height: 8),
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
          child: Text(
            _guardando ? 'Guardando…' : (_edicion ? 'Guardar' : 'Crear'),
          ),
        ),
      ],
    );
  }
}
