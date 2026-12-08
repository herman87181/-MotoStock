import 'package:material_ui/material_ui.dart';

import '../api/models.dart';
import '../state/app_state.dart';
import '../theme.dart';
import '../utils/devoluciones.dart';
import '../widgets/comunes.dart';

/// Devolución parcial: unidades aptas (vuelven a stock) y dañadas (no vuelven).
/// El reembolso es el importe exacto de la fórmula de piso (docs/02).
/// Con [anular], todas las unidades vuelven y el propietario indica cuántas
/// llegaron dañadas (RN-34); el reembolso sigue los pagos originales.
/// Devuelve true si se registró.
class DialogoDevolucion extends StatefulWidget {
  const DialogoDevolucion({
    super.key,
    required this.state,
    required this.venta,
    this.anular = false,
  });

  final AppState state;
  final Venta venta;
  final bool anular;

  @override
  State<DialogoDevolucion> createState() => _DialogoDevolucionState();
}

class _DialogoDevolucionState extends State<DialogoDevolucion> {
  final _motivo = TextEditingController();
  final Map<String, TextEditingController> _aptas = {};
  final Map<String, TextEditingController> _danadas = {};
  Map<String, DevueltoLinea>? _previas;
  late String _metodo = widget.venta.pagos.isNotEmpty
      ? widget.venta.pagos.first.metodo
      : 'EFECTIVO';
  bool _enviando = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    for (final detalle in widget.venta.detalles) {
      _aptas[detalle.id] = TextEditingController(text: '0');
      _danadas[detalle.id] = TextEditingController(text: '0');
    }
    _cargarPrevias();
  }

  @override
  void dispose() {
    _motivo.dispose();
    for (final c in [..._aptas.values, ..._danadas.values]) {
      c.dispose();
    }
    super.dispose();
  }

  Future<void> _cargarPrevias() async {
    try {
      final devoluciones = await widget.state.servicio.devoluciones(
        widget.venta.id,
      );
      if (!mounted) return;
      setState(() {
        _previas = devueltoPorLinea([
          for (final devolucion in devoluciones)
            for (final d in devolucion.detalles)
              (
                detalleVentaId: d.detalleVentaId,
                cantidad: d.cantidad,
                importeCentimos: d.importeCentimos,
              ),
        ]);
      });
    } catch (error) {
      if (mounted) setState(() => _error = mensajeDeError(error));
    }
  }

  int _valor(TextEditingController c) => int.tryParse(c.text.trim()) ?? -1;

  String _aptasAnulacion(DetalleVenta detalle) {
    final danadas = _valor(_danadas[detalle.id]!);
    final aptas = _pendiente(detalle) - danadas;
    return danadas < 0 || aptas < 0 ? '—' : '$aptas';
  }

  int _pendiente(DetalleVenta detalle) =>
      detalle.cantidad - (_previas?[detalle.id]?.cantidad ?? 0);

  /// Error de validación o null; también calcula el importe.
  (String?, ({List<Map<String, dynamic>> detalles, int importeCentimos})?)
  _calcular() {
    final previas = _previas;
    if (previas == null) return ('Cargando devoluciones previas…', null);
    final cantidades = <String, CantidadesDevolucion>{};
    for (final detalle in widget.venta.detalles) {
      final danadas = _valor(_danadas[detalle.id]!);
      final aptas = widget.anular
          ? (danadas < 0 ? -1 : _pendiente(detalle) - danadas)
          : _valor(_aptas[detalle.id]!);
      if (aptas < 0 || danadas < 0) {
        return ('Las cantidades deben ser enteros de 0 o más.', null);
      }
      if (aptas + danadas > _pendiente(detalle)) {
        return (
          '${detalle.nombreProducto}: solo quedan ${_pendiente(detalle)} '
              'por devolver.',
          null,
        );
      }
      if (aptas + danadas > 0) {
        cantidades[detalle.id] = CantidadesDevolucion(
          aptas: aptas,
          danadas: danadas,
        );
      }
    }
    if (cantidades.isEmpty) return ('Indica al menos una unidad.', null);
    final calculo = calcularDevolucion(
      lineas: [
        for (final d in widget.venta.detalles)
          LineaDevolvible(
            detalleVentaId: d.id,
            cantidad: d.cantidad,
            totalCentimos: d.totalCentimos,
          ),
      ],
      previas: previas,
      cantidades: cantidades,
    );
    return (null, calculo);
  }

  Future<void> _registrar() async {
    final (error, calculo) = _calcular();
    final motivo = _motivo.text.trim();
    if (error != null || calculo == null) {
      setState(() => _error = error);
      return;
    }
    if (motivo.isEmpty) {
      setState(() => _error = 'El motivo es obligatorio.');
      return;
    }
    setState(() {
      _enviando = true;
      _error = null;
    });
    try {
      if (widget.anular) {
        await widget.state.servicio.anularVenta(
          venta: widget.venta,
          motivo: motivo,
          detalles: calculo.detalles,
        );
      } else {
        await widget.state.servicio.registrarDevolucion(
          ventaId: widget.venta.id,
          motivo: motivo,
          detalles: calculo.detalles,
          reembolsos: [
            if (calculo.importeCentimos > 0)
              {'metodo': _metodo, 'importe_centimos': calculo.importeCentimos},
          ],
        );
      }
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

  Widget _campo(TextEditingController controlador, String etiqueta) => SizedBox(
    width: 80,
    child: TextField(
      controller: controlador,
      keyboardType: TextInputType.number,
      decoration: InputDecoration(labelText: etiqueta, isDense: true),
      onChanged: (_) => setState(() {}),
    ),
  );

  @override
  Widget build(BuildContext context) {
    final (errorCalculo, calculo) = _calcular();
    return AlertDialog(
      title: Text(
        '${widget.anular ? 'Anular venta' : 'Devolver productos'} · '
        '${widget.venta.codigoVenta}',
      ),
      content: SizedBox(
        width: 620,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              for (final detalle in widget.venta.detalles)
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 6),
                  child: Row(
                    children: [
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              detalle.nombreProducto,
                              style: const TextStyle(
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                            Text(
                              'Vendidas ${detalle.cantidad} · por devolver '
                              '${_previas == null ? '…' : _pendiente(detalle)}'
                              ' · ${soles(detalle.totalCentimos)}',
                              style: const TextStyle(
                                fontSize: 12,
                                color: textoSuave,
                              ),
                            ),
                          ],
                        ),
                      ),
                      if (widget.anular)
                        SizedBox(
                          width: 80,
                          child: Text(
                            'Aptas: ${_aptasAnulacion(detalle)}',
                            textAlign: TextAlign.center,
                          ),
                        )
                      else
                        _campo(_aptas[detalle.id]!, 'Aptas'),
                      const SizedBox(width: 8),
                      _campo(_danadas[detalle.id]!, 'Dañadas'),
                    ],
                  ),
                ),
              const SizedBox(height: 8),
              Text(
                widget.anular
                    ? 'Se anulan todas las unidades. Las aptas vuelven al '
                          'stock; las dañadas no. La venta no se borra.'
                    : 'Las aptas vuelven al stock; las dañadas solo se '
                          'reembolsan.',
                style: const TextStyle(fontSize: 12, color: textoSuave),
              ),
              const SizedBox(height: 12),
              TextField(
                controller: _motivo,
                decoration: const InputDecoration(labelText: 'Motivo'),
              ),
              const SizedBox(height: 12),
              Row(
                children: [
                  if (widget.anular)
                    const Text('Reembolso por los pagos originales')
                  else ...[
                    const Text('Reembolso por '),
                    DropdownButton<String>(
                      value: _metodo,
                      items: const [
                        DropdownMenuItem(
                          value: 'EFECTIVO',
                          child: Text('Efectivo'),
                        ),
                        DropdownMenuItem(value: 'YAPE', child: Text('Yape')),
                        DropdownMenuItem(value: 'PLIN', child: Text('Plin')),
                      ],
                      onChanged: (valor) => setState(() => _metodo = valor!),
                    ),
                  ],
                  const Spacer(),
                  Text(
                    calculo == null ? '—' : soles(calculo.importeCentimos),
                    style: const TextStyle(
                      fontWeight: FontWeight.w800,
                      fontSize: 18,
                    ),
                  ),
                ],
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
          onPressed: _enviando || errorCalculo != null ? null : _registrar,
          child: Text(
            _enviando
                ? 'Registrando…'
                : widget.anular
                ? 'Anular venta'
                : 'Registrar devolución',
          ),
        ),
      ],
    );
  }
}
