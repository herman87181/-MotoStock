import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:intl/intl.dart';

import '../datos/repositorio.dart';
import '../estado/app_estado.dart';
import '../modelos.dart';
import '../theme.dart';
import '../widgets/comunes.dart';

enum FiltroInventario { todos, stockBajo, agotado }

class PantallaInventario extends StatefulWidget {
  const PantallaInventario({super.key, required this.state});

  final AppState state;

  @override
  State<PantallaInventario> createState() => _PantallaInventarioState();
}

class _PantallaInventarioState extends State<PantallaInventario> {
  final _buscar = TextEditingController();
  List<InventarioItem> _items = const [];
  InventarioItem? _seleccionado;
  List<KardexItem> _kardex = const [];
  FiltroInventario _filtro = FiltroInventario.todos;
  bool _cargando = true;
  bool _cargandoKardex = false;
  String? _error;

  Repositorio get _repo => widget.state.repositorio;

  @override
  void initState() {
    super.initState();
    _cargar();
  }

  @override
  void dispose() {
    _buscar.dispose();
    super.dispose();
  }

  Future<void> _cargar() async {
    setState(() {
      _cargando = true;
      _error = null;
    });
    try {
      final items = await _repo.inventario(
        buscar: _buscar.text.trim(),
        stockBajo: _filtro == FiltroInventario.stockBajo,
        agotado: _filtro == FiltroInventario.agotado,
      );
      if (!mounted) return;
      final previo = _seleccionado?.productoId;
      InventarioItem? actualizado;
      if (previo != null) {
        for (final item in items) {
          if (item.productoId == previo) {
            actualizado = item;
            break;
          }
        }
      }
      setState(() {
        _items = items;
        _seleccionado = actualizado;
        _cargando = false;
        if (actualizado == null) _kardex = const [];
      });
      if (actualizado != null) await _cargarKardex(actualizado);
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _error = mensajeDeError(error);
        _cargando = false;
      });
    }
  }

  Future<void> _seleccionar(InventarioItem item) async {
    setState(() => _seleccionado = item);
    await _cargarKardex(item);
  }

  Future<void> _cargarKardex(InventarioItem item) async {
    setState(() => _cargandoKardex = true);
    try {
      final movimientos = await _repo.kardex(item.productoId);
      if (!mounted || _seleccionado?.productoId != item.productoId) return;
      setState(() {
        _kardex = movimientos;
        _cargandoKardex = false;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _kardex = const [];
        _cargandoKardex = false;
      });
      mostrarSnack(context, mensajeDeError(error), error: true);
    }
  }

  Future<void> _registrar(InventarioItem item, TipoMovimiento tipo) async {
    final datos = await showDialog<DatosMovimiento>(
      context: context,
      builder: (_) => DialogoMovimiento(item: item, tipo: tipo),
    );
    if (datos == null) return;
    try {
      switch (tipo) {
        case TipoMovimiento.entrada:
          await _repo.registrarEntrada(
            productoId: item.productoId,
            cantidad: datos.cantidad,
            proveedor: datos.proveedor,
            motivo: datos.motivo,
          );
        case TipoMovimiento.salida:
          await _repo.registrarSalida(
            productoId: item.productoId,
            cantidad: datos.cantidad,
            motivo: datos.motivo!,
          );
        case TipoMovimiento.ajuste:
          await _repo.registrarAjuste(
            productoId: item.productoId,
            delta: datos.cantidad,
            motivo: datos.motivo!,
          );
      }
      if (mounted) mostrarSnack(context, '${tipo.titulo} registrada.');
    } catch (error) {
      if (mounted) mostrarSnack(context, mensajeDeError(error), error: true);
    } finally {
      await _cargar();
    }
  }

  @override
  Widget build(BuildContext context) {
    return Padding(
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
                      'Inventario',
                      style: Theme.of(context).textTheme.headlineSmall
                          ?.copyWith(fontWeight: FontWeight.w800),
                    ),
                    const Text(
                      'Stock actual y kardex. El stock solo cambia mediante '
                      'movimientos registrados.',
                      style: TextStyle(color: textoSuave),
                    ),
                  ],
                ),
              ),
              OutlinedButton.icon(
                onPressed: _cargar,
                icon: const Icon(Icons.refresh),
                label: const Text('Actualizar'),
              ),
            ],
          ),
          const SizedBox(height: 14),
          Wrap(
            spacing: 12,
            runSpacing: 10,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              SizedBox(
                width: 320,
                child: TextField(
                  controller: _buscar,
                  decoration: const InputDecoration(
                    prefixIcon: Icon(Icons.search),
                    hintText: 'Buscar por nombre o código',
                  ),
                  onSubmitted: (_) => _cargar(),
                ),
              ),
              SegmentedButton<FiltroInventario>(
                segments: const [
                  ButtonSegment(
                    value: FiltroInventario.todos,
                    label: Text('Todos'),
                  ),
                  ButtonSegment(
                    value: FiltroInventario.stockBajo,
                    label: Text('Stock bajo'),
                  ),
                  ButtonSegment(
                    value: FiltroInventario.agotado,
                    label: Text('Agotados'),
                  ),
                ],
                selected: {_filtro},
                onSelectionChanged: (valor) {
                  setState(() => _filtro = valor.first);
                  _cargar();
                },
              ),
            ],
          ),
          const SizedBox(height: 14),
          Expanded(child: _contenido()),
        ],
      ),
    );
  }

  Widget _contenido() {
    if (_cargando) return const Cargando(mensaje: 'Cargando inventario…');
    if (_error != null) {
      return MensajeVacio(
        titulo: 'No se pudo cargar el inventario',
        detalle: _error,
        icono: Icons.error_outline,
        accion: FilledButton.icon(
          onPressed: _cargar,
          icon: const Icon(Icons.refresh),
          label: const Text('Reintentar'),
        ),
      );
    }
    if (_items.isEmpty) {
      return const MensajeVacio(
        titulo: 'Sin productos para este filtro',
        detalle: 'Registra productos en Productos o cambia el filtro.',
        icono: Icons.warehouse_outlined,
      );
    }
    final lista = _ListaInventario(
      items: _items,
      seleccionado: _seleccionado?.productoId,
      alSeleccionar: _seleccionar,
    );
    final seleccionado = _seleccionado;
    final detalle = seleccionado == null
        ? const Tarjeta(
            child: MensajeVacio(
              titulo: 'Selecciona un producto',
              detalle: 'Verás su kardex y podrás registrar movimientos.',
              icono: Icons.touch_app_outlined,
            ),
          )
        : _DetalleInventario(
            item: seleccionado,
            kardex: _kardex,
            cargando: _cargandoKardex,
            alRegistrar: (tipo) => _registrar(seleccionado, tipo),
          );
    return LayoutBuilder(
      builder: (context, restricciones) {
        if (restricciones.maxWidth < 980) {
          return ListView(
            children: [lista, const SizedBox(height: 14), detalle],
          );
        }
        return Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(flex: 5, child: SingleChildScrollView(child: lista)),
            const SizedBox(width: 16),
            Expanded(flex: 6, child: SingleChildScrollView(child: detalle)),
          ],
        );
      },
    );
  }
}

/// Indica si el stock está agotado o en el umbral mínimo configurado.
String? estadoStock(int stock, int? minimo) {
  if (stock == 0) return 'Agotado';
  if (minimo != null && stock <= minimo) return 'Stock bajo';
  return null;
}

class _ListaInventario extends StatelessWidget {
  const _ListaInventario({
    required this.items,
    required this.seleccionado,
    required this.alSeleccionar,
  });

  final List<InventarioItem> items;
  final String? seleccionado;
  final void Function(InventarioItem) alSeleccionar;

  @override
  Widget build(BuildContext context) {
    return Tarjeta(
      titulo: '${items.length} productos',
      padding: const EdgeInsets.fromLTRB(0, 18, 0, 8),
      child: Column(
        children: [
          for (final item in items)
            _FilaInventario(
              item: item,
              activa: item.productoId == seleccionado,
              alTocar: () => alSeleccionar(item),
            ),
        ],
      ),
    );
  }
}

class _FilaInventario extends StatelessWidget {
  const _FilaInventario({
    required this.item,
    required this.activa,
    required this.alTocar,
  });

  final InventarioItem item;
  final bool activa;
  final VoidCallback alTocar;

  @override
  Widget build(BuildContext context) {
    final estado = estadoStock(item.stockActual, item.stockMinimo);
    return Material(
      color: activa ? verdeClaro : Colors.transparent,
      child: InkWell(
        onTap: alTocar,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 18, vertical: 10),
          child: Row(
            children: [
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      item.nombre,
                      style: const TextStyle(fontWeight: FontWeight.w600),
                      overflow: TextOverflow.ellipsis,
                    ),
                    Text(
                      '${item.codigoInterno} · ${item.categoriaNombre}',
                      style: const TextStyle(fontSize: 12, color: textoSuave),
                    ),
                  ],
                ),
              ),
              if (!item.activo) ...[
                const EtiquetaEstado(texto: 'Inactivo', color: textoSuave),
                const SizedBox(width: 8),
              ],
              if (estado != null) ...[
                EtiquetaEstado(
                  texto: estado,
                  color: item.stockActual == 0
                      ? const Color(0xFF9B1C1C)
                      : const Color(0xFF8A6D00),
                ),
                const SizedBox(width: 10),
              ],
              SizedBox(
                width: 64,
                child: Text(
                  '${item.stockActual}',
                  textAlign: TextAlign.right,
                  style: const TextStyle(
                    fontSize: 16,
                    fontWeight: FontWeight.w700,
                    fontFeatures: [FontFeature.tabularFigures()],
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _DetalleInventario extends StatelessWidget {
  const _DetalleInventario({
    required this.item,
    required this.kardex,
    required this.cargando,
    required this.alRegistrar,
  });

  final InventarioItem item;
  final List<KardexItem> kardex;
  final bool cargando;
  final void Function(TipoMovimiento) alRegistrar;

  @override
  Widget build(BuildContext context) {
    final formato = DateFormat('dd/MM/yyyy HH:mm');
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Tarjeta(
          titulo: item.nombre,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (!item.activo)
                const Padding(
                  padding: EdgeInsets.only(bottom: 12),
                  child: Aviso(
                    texto:
                        'Este producto está inactivo. Puedes consultar su '
                        'kardex y corregir existencias, pero no aparece como activo.',
                  ),
                ),
              Wrap(
                spacing: 28,
                runSpacing: 12,
                children: [
                  Dato(
                    etiqueta: 'Stock actual',
                    valor: '${item.stockActual}',
                    destacado: true,
                  ),
                  Dato(
                    etiqueta: 'Stock mínimo',
                    valor: item.stockMinimo?.toString() ?? 'Sin umbral',
                  ),
                  Dato(
                    etiqueta: 'Precio de venta',
                    valor: soles(item.precioVentaCentimos),
                  ),
                  Dato(etiqueta: 'Código interno', valor: item.codigoInterno),
                ],
              ),
              const SizedBox(height: 16),
              Wrap(
                spacing: 10,
                runSpacing: 10,
                children: [
                  for (final tipo in TipoMovimiento.values)
                    OutlinedButton.icon(
                      onPressed: () => alRegistrar(tipo),
                      icon: Icon(tipo.icono),
                      label: Text(tipo.titulo),
                    ),
                ],
              ),
            ],
          ),
        ),
        const SizedBox(height: 14),
        Tarjeta(
          titulo: 'Kardex',
          child: cargando
              ? const Padding(
                  padding: EdgeInsets.all(20),
                  child: Cargando(mensaje: 'Cargando movimientos…'),
                )
              : kardex.isEmpty
              ? const MensajeVacio(
                  titulo: 'Sin movimientos',
                  detalle: 'El stock inicial y los movimientos aparecerán aquí.',
                  icono: Icons.history,
                )
              : Column(
                  children: [
                    for (final movimiento in kardex)
                      ListTile(
                        dense: true,
                        contentPadding: EdgeInsets.zero,
                        leading: Icon(
                          movimiento.cantidad >= 0
                              ? Icons.arrow_downward
                              : Icons.arrow_upward,
                          color: movimiento.cantidad >= 0
                              ? verdeMotoStock
                              : const Color(0xFF9B1C1C),
                        ),
                        title: Text(etiquetaMovimiento(movimiento.tipo)),
                        subtitle: Text(
                          [
                            formato.format(movimiento.creadoEn.toLocal()),
                            if (movimiento.motivo != null) movimiento.motivo!,
                            if (movimiento.proveedor != null)
                              'Prov.: ${movimiento.proveedor}',
                          ].join(' · '),
                        ),
                        trailing: Text(
                          '${movimiento.cantidad > 0 ? '+' : ''}'
                          '${movimiento.cantidad}  →  ${movimiento.stockResultante}',
                          style: const TextStyle(
                            fontWeight: FontWeight.w600,
                            fontFeatures: [FontFeature.tabularFigures()],
                          ),
                        ),
                      ),
                  ],
                ),
        ),
      ],
    );
  }
}

enum TipoMovimiento {
  entrada('Entrada', Icons.add_box_outlined),
  salida('Salida', Icons.outbox_outlined),
  ajuste('Ajuste', Icons.tune);

  const TipoMovimiento(this.titulo, this.icono);

  final String titulo;
  final IconData icono;
}

class DatosMovimiento {
  const DatosMovimiento({
    required this.cantidad,
    this.motivo,
    this.proveedor,
  });

  /// Para entradas y salidas es positiva; para ajustes es el delta con signo.
  final int cantidad;
  final String? motivo;
  final String? proveedor;
}

/// Valida los datos de un movimiento manual. Devuelve un mensaje o null.
String? validarMovimiento({
  required TipoMovimiento tipo,
  required int stockActual,
  required int? cantidad,
  required String motivo,
}) {
  if (cantidad == null) return 'Ingresa una cantidad entera.';
  if (tipo == TipoMovimiento.ajuste) {
    if (cantidad == 0) return 'El ajuste no puede ser cero.';
    if (stockActual + cantidad < 0) {
      return 'El stock resultante no puede ser negativo.';
    }
  } else {
    if (cantidad <= 0) return 'La cantidad debe ser mayor que cero.';
    if (tipo == TipoMovimiento.salida && cantidad > stockActual) {
      return 'No hay stock suficiente (disponible: $stockActual).';
    }
  }
  if (tipo != TipoMovimiento.entrada && motivo.trim().isEmpty) {
    return 'El motivo es obligatorio.';
  }
  return null;
}

class DialogoMovimiento extends StatefulWidget {
  const DialogoMovimiento({super.key, required this.item, required this.tipo});

  final InventarioItem item;
  final TipoMovimiento tipo;

  @override
  State<DialogoMovimiento> createState() => _DialogoMovimientoState();
}

class _DialogoMovimientoState extends State<DialogoMovimiento> {
  final _cantidad = TextEditingController();
  final _motivo = TextEditingController();
  final _proveedor = TextEditingController();
  String? _error;

  @override
  void dispose() {
    _cantidad.dispose();
    _motivo.dispose();
    _proveedor.dispose();
    super.dispose();
  }

  void _aceptar() {
    final cantidad = int.tryParse(_cantidad.text.trim());
    final error = validarMovimiento(
      tipo: widget.tipo,
      stockActual: widget.item.stockActual,
      cantidad: cantidad,
      motivo: _motivo.text,
    );
    if (error != null) {
      setState(() => _error = error);
      return;
    }
    final motivo = _motivo.text.trim();
    final proveedor = _proveedor.text.trim();
    Navigator.of(context).pop(
      DatosMovimiento(
        cantidad: cantidad!,
        motivo: motivo.isEmpty ? null : motivo,
        proveedor: proveedor.isEmpty ? null : proveedor,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final tipo = widget.tipo;
    final esAjuste = tipo == TipoMovimiento.ajuste;
    return AlertDialog(
      title: Text('${tipo.titulo} · ${widget.item.nombre}'),
      content: SizedBox(
        width: 420,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              'Stock actual: ${widget.item.stockActual}',
              style: const TextStyle(color: textoSuave),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _cantidad,
              autofocus: true,
              keyboardType: TextInputType.numberWithOptions(signed: esAjuste),
              inputFormatters: [
                FilteringTextInputFormatter.allow(
                  esAjuste ? RegExp(r'[0-9-]') : RegExp(r'[0-9]'),
                ),
              ],
              decoration: InputDecoration(
                labelText: esAjuste
                    ? 'Diferencia (+ suma, − resta)'
                    : 'Cantidad',
              ),
              onSubmitted: (_) => _aceptar(),
            ),
            if (tipo == TipoMovimiento.entrada) ...[
              const SizedBox(height: 12),
              TextField(
                controller: _proveedor,
                decoration: const InputDecoration(
                  labelText: 'Proveedor (opcional)',
                ),
              ),
            ],
            const SizedBox(height: 12),
            TextField(
              controller: _motivo,
              decoration: InputDecoration(
                labelText: tipo == TipoMovimiento.entrada
                    ? 'Nota (opcional)'
                    : 'Motivo (obligatorio)',
              ),
              onSubmitted: (_) => _aceptar(),
            ),
            if (_error != null) ...[
              const SizedBox(height: 12),
              Aviso(texto: _error!, esError: true),
            ],
            const SizedBox(height: 10),
            Text(
              tipo == TipoMovimiento.entrada
                  ? 'La entrada suma existencias y queda en el kardex.'
                  : tipo == TipoMovimiento.salida
                  ? 'La salida descuenta existencias y exige un motivo.'
                  : 'El ajuste corrige el stock con un motivo justificado. '
                        'No se puede dejar el stock en negativo.',
              style: const TextStyle(fontSize: 11, color: textoSuave),
            ),
          ],
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: const Text('Cancelar'),
        ),
        FilledButton(
          onPressed: _aceptar,
          child: Text('Registrar ${tipo.titulo.toLowerCase()}'),
        ),
      ],
    );
  }
}
