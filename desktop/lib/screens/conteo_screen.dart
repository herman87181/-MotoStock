import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../api/models.dart';
import '../state/app_state.dart';
import '../theme.dart';
import '../utils/conteo.dart';
import '../widgets/comunes.dart';

/// Conteo físico general o parcial (docs/02). El stock no cambia hasta
/// confirmar; la confirmación genera un ajuste por las diferencias.
class PantallaConteo extends StatefulWidget {
  const PantallaConteo({
    super.key,
    required this.state,
    required this.productos,
  });

  final AppState state;

  /// Inventario cargado, para nombres y para elegir un conteo parcial.
  final List<InventarioItem> productos;

  @override
  State<PantallaConteo> createState() => _PantallaConteoState();
}

class _PantallaConteoState extends State<PantallaConteo> {
  Conteo? _conteo;
  final Map<String, TextEditingController> _contados = {};
  final Set<String> _seleccion = {};
  Map<String, int> _stockActual = {};
  bool _cargando = true;
  bool _ocupado = false;
  String? _error;

  late final Map<String, InventarioItem> _porId = {
    for (final item in widget.productos) item.productoId: item,
  };

  @override
  void initState() {
    super.initState();
    _cargar();
  }

  @override
  void dispose() {
    for (final c in _contados.values) {
      c.dispose();
    }
    super.dispose();
  }

  Future<void> _cargar() async {
    setState(() {
      _cargando = true;
      _error = null;
    });
    try {
      final conteos = await widget.state.servicio.conteos();
      final abierto = conteos.where((c) => c.abierto).firstOrNull;
      final detalle = abierto == null
          ? null
          : await widget.state.servicio.conteo(abierto.id);
      // Stock vigente para avisar si cambió desde que se registró el conteo (F9-11).
      final inventario = detalle == null
          ? const <InventarioItem>[]
          : await widget.state.servicio.inventario();
      if (!mounted) return;
      _aplicar(detalle);
      setState(() {
        _stockActual = {
          for (final item in inventario) item.productoId: item.stockActual,
        };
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

  void _aplicar(Conteo? conteo) {
    _conteo = conteo;
    if (conteo == null) return;
    for (final detalle in conteo.detalles) {
      final controlador = _contados.putIfAbsent(
        detalle.productoId,
        TextEditingController.new,
      );
      controlador.text = detalle.cantidadContada?.toString() ?? '';
    }
  }

  Future<void> _ejecutar(Future<Conteo?> Function() accion) async {
    setState(() {
      _ocupado = true;
      _error = null;
    });
    try {
      final resultado = await accion();
      if (!mounted) return;
      setState(() {
        _aplicar(resultado?.abierto == true ? resultado : null);
        _ocupado = false;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _error = mensajeDeError(error);
        _ocupado = false;
      });
    }
  }

  Future<void> _iniciar(String tipo) => _ejecutar(
    () => widget.state.servicio.iniciarConteo(
      tipo: tipo,
      productoIds: _seleccion.toList(),
    ),
  );

  /// Cantidades editadas; null si alguna no es un entero válido.
  Map<String, int?>? _cantidades() {
    final conteo = _conteo!;
    final cambios = <String, int?>{};
    for (final detalle in conteo.detalles) {
      final texto = _contados[detalle.productoId]?.text.trim() ?? '';
      final valor = texto.isEmpty ? null : int.tryParse(texto);
      if (texto.isNotEmpty && (valor == null || valor < 0)) return null;
      if (valor != detalle.cantidadContada) cambios[detalle.productoId] = valor;
    }
    return cambios;
  }

  Future<void> _guardar() async {
    final cambios = _cantidades();
    if (cambios == null) {
      setState(() => _error = 'Las cantidades deben ser enteros de 0 o más.');
      return;
    }
    if (cambios.isEmpty) return;
    await _ejecutar(
      () => widget.state.servicio.guardarConteo(
        conteo: _conteo!,
        cantidades: cambios,
      ),
    );
  }

  Future<void> _confirmar() async {
    if ((_cantidades() ?? const {}).isNotEmpty) {
      setState(() => _error = 'Guarda las cantidades antes de confirmar.');
      return;
    }
    await _refrescarStock();
    if (!mounted) return;
    final noContados = _conteo!.detalles
        .where((d) => d.cantidadContada == null)
        .length;
    final datos = await showDialog<(String, bool)>(
      context: context,
      builder: (contexto) => _DialogoConfirmarConteo(
        noContados: noContados,
        stocksCambiados: _desviados().length,
      ),
    );
    if (datos == null) return;
    await _ejecutar(
      () => widget.state.servicio.confirmarConteo(
        conteo: _conteo!,
        motivo: datos.$1,
        aceptarNoContados: datos.$2,
      ),
    );
    if (mounted && _error == null) {
      mostrarSnack(context, 'Conteo confirmado y stock ajustado.');
    }
  }

  /// Productos cuyo stock vigente difiere del esperado del conteo (F9-11).
  List<DetalleConteo> _desviados() => _conteo!.detalles
      .where(
        (d) => stockCambioEnConteo(d.stockEsperado, _stockActual[d.productoId]),
      )
      .toList(growable: false);

  Future<void> _refrescarStock() async {
    try {
      final inventario = await widget.state.servicio.inventario();
      if (!mounted) return;
      setState(() {
        _stockActual = {
          for (final item in inventario) item.productoId: item.stockActual,
        };
      });
    } catch (_) {
      // Sin red se mantiene la última foto conocida; el servidor valida al confirmar.
    }
  }

  Future<void> _cancelar() async {
    final ok = await confirmar(
      context,
      titulo: 'Cancelar conteo',
      mensaje: 'Se descartan las cantidades contadas; el stock no cambia.',
      accion: 'Cancelar conteo',
    );
    if (!ok) return;
    await _ejecutar(() => widget.state.servicio.cancelarConteo(_conteo!));
  }

  @override
  Widget build(BuildContext context) {
    final autoridad = widget.state.tieneAutoridad;
    return Scaffold(
      appBar: AppBar(title: const Text('Conteo físico')),
      body: Padding(
        padding: const EdgeInsets.all(20),
        child: _cargando
            ? const Cargando(mensaje: 'Cargando conteos…')
            : Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (!autoridad)
                    const Aviso(
                      texto:
                          'Esta PC no tiene la autoridad comercial: no puede '
                          'iniciar, guardar ni confirmar conteos.',
                    ),
                  if (_error != null) ...[
                    const SizedBox(height: 10),
                    Aviso(texto: _error!, esError: true),
                  ],
                  const SizedBox(height: 10),
                  Expanded(
                    child: _conteo == null
                        ? _sinConteo(autoridad)
                        : _conConteo(autoridad),
                  ),
                ],
              ),
      ),
    );
  }

  Widget _sinConteo(bool autoridad) {
    final habilitado = autoridad && !_ocupado;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        const Text(
          'No hay un conteo en curso. Un conteo general incluye todos los '
          'productos activos; uno parcial solo los que marques abajo.',
          style: TextStyle(color: textoSuave),
        ),
        const SizedBox(height: 12),
        Wrap(
          spacing: 10,
          children: [
            FilledButton.icon(
              onPressed: habilitado ? () => _iniciar('GENERAL') : null,
              icon: const Icon(Icons.fact_check_outlined),
              label: const Text('Iniciar conteo general'),
            ),
            OutlinedButton.icon(
              onPressed: habilitado && _seleccion.isNotEmpty
                  ? () => _iniciar('PARCIAL')
                  : null,
              icon: const Icon(Icons.checklist),
              label: Text('Iniciar conteo parcial (${_seleccion.length})'),
            ),
          ],
        ),
        const SizedBox(height: 12),
        Expanded(
          child: ListView(
            children: [
              for (final item in widget.productos.where((p) => p.activo))
                CheckboxListTile(
                  dense: true,
                  value: _seleccion.contains(item.productoId),
                  title: Text(item.nombre),
                  subtitle: Text(
                    '${item.codigoInterno} · stock ${item.stockActual}',
                  ),
                  onChanged: (marcado) => setState(() {
                    if (marcado == true) {
                      _seleccion.add(item.productoId);
                    } else {
                      _seleccion.remove(item.productoId);
                    }
                  }),
                ),
            ],
          ),
        ),
      ],
    );
  }

  Widget _conConteo(bool autoridad) {
    final conteo = _conteo!;
    final habilitado = autoridad && !_ocupado;
    final formato = DateFormat('dd/MM/yyyy HH:mm');
    final contados = conteo.detalles
        .where((d) => d.cantidadContada != null)
        .length;
    final desviados = _desviados();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(
          'Conteo ${conteo.tipo == 'GENERAL' ? 'general' : 'parcial'} '
          'iniciado el ${formato.format(conteo.iniciadoEn.toLocal())} · '
          '$contados de ${conteo.detalles.length} contados',
          style: const TextStyle(fontWeight: FontWeight.w600),
        ),
        const SizedBox(height: 4),
        const Text(
          'Ventas y movimientos siguen permitidos: el esperado se actualiza al '
          'guardar cada cantidad.',
          style: TextStyle(color: textoSuave, fontSize: 12),
        ),
        const SizedBox(height: 10),
        Expanded(
          child: ListView.separated(
            itemCount: conteo.detalles.length,
            separatorBuilder: (_, _) => const Divider(height: 1),
            itemBuilder: (context, indice) {
              final detalle = conteo.detalles[indice];
              final item = _porId[detalle.productoId];
              final diferencia = detalle.diferencia;
              final actual = _stockActual[detalle.productoId];
              final cambio = stockCambioEnConteo(detalle.stockEsperado, actual);
              return Padding(
                padding: const EdgeInsets.symmetric(vertical: 6),
                child: Row(
                  children: [
                    Expanded(child: Text(item?.nombre ?? detalle.productoId)),
                    SizedBox(
                      width: 150,
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text('Esperado ${detalle.stockEsperado}'),
                          if (cambio)
                            Text(
                              'Actual $actual',
                              style: const TextStyle(
                                color: Color(0xFF9B1C1C),
                                fontSize: 11,
                              ),
                            ),
                        ],
                      ),
                    ),
                    SizedBox(
                      width: 100,
                      child: TextField(
                        controller: _contados[detalle.productoId],
                        enabled: habilitado,
                        keyboardType: TextInputType.number,
                        decoration: const InputDecoration(
                          labelText: 'Contado',
                          isDense: true,
                        ),
                      ),
                    ),
                    SizedBox(
                      width: 90,
                      child: Text(
                        diferencia == null
                            ? '—'
                            : (diferencia > 0 ? '+$diferencia' : '$diferencia'),
                        textAlign: TextAlign.right,
                        style: TextStyle(
                          fontWeight: FontWeight.w700,
                          color: diferencia == null || diferencia == 0
                              ? textoSuave
                              : const Color(0xFF9B1C1C),
                        ),
                      ),
                    ),
                  ],
                ),
              );
            },
          ),
        ),
        const SizedBox(height: 10),
        if (desviados.isNotEmpty) ...[
          Aviso(
            texto:
                'El stock de ${desviados.length} producto(s) cambió desde que '
                'se registró el conteo. La base del ajuste se toma al guardar '
                'cada cantidad (H-22): revisa lo contado antes de confirmar.',
          ),
          const SizedBox(height: 10),
        ],
        Wrap(
          spacing: 10,
          children: [
            FilledButton.tonal(
              onPressed: habilitado ? _guardar : null,
              child: const Text('Guardar cantidades'),
            ),
            FilledButton(
              onPressed: habilitado ? _confirmar : null,
              child: const Text('Confirmar y ajustar stock'),
            ),
            TextButton(
              onPressed: habilitado ? _cancelar : null,
              child: const Text('Cancelar conteo'),
            ),
          ],
        ),
      ],
    );
  }
}

class _DialogoConfirmarConteo extends StatefulWidget {
  const _DialogoConfirmarConteo({
    required this.noContados,
    required this.stocksCambiados,
  });

  final int noContados;
  final int stocksCambiados;

  @override
  State<_DialogoConfirmarConteo> createState() =>
      _DialogoConfirmarConteoState();
}

class _DialogoConfirmarConteoState extends State<_DialogoConfirmarConteo> {
  final _motivo = TextEditingController(text: 'Conteo físico');
  bool _aceptar = false;

  @override
  void dispose() {
    _motivo.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final listo =
        _motivo.text.trim().isNotEmpty && (widget.noContados == 0 || _aceptar);
    return AlertDialog(
      title: const Text('Confirmar conteo'),
      content: SizedBox(
        width: 420,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const Text(
              'Se registrará un ajuste de inventario por las diferencias. '
              'No se puede deshacer; un error se corrige con otro ajuste.',
            ),
            if (widget.stocksCambiados > 0) ...[
              const SizedBox(height: 12),
              Aviso(
                texto:
                    'El stock de ${widget.stocksCambiados} producto(s) cambió '
                    'después de registrar el conteo. La base del ajuste se toma '
                    'al guardar cada cantidad (H-22): verifica que lo contado '
                    'siga siendo correcto.',
              ),
            ],
            const SizedBox(height: 12),
            TextField(
              controller: _motivo,
              decoration: const InputDecoration(labelText: 'Motivo'),
              onChanged: (_) => setState(() {}),
            ),
            if (widget.noContados > 0)
              CheckboxListTile(
                contentPadding: EdgeInsets.zero,
                value: _aceptar,
                onChanged: (valor) => setState(() => _aceptar = valor == true),
                title: Text(
                  'Hay ${widget.noContados} productos sin contar: dejarlos '
                  'sin cambios.',
                ),
              ),
          ],
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: const Text('Volver'),
        ),
        FilledButton(
          onPressed: listo
              ? () => Navigator.of(context).pop((_motivo.text.trim(), _aceptar))
              : null,
          child: const Text('Confirmar'),
        ),
      ],
    );
  }
}
