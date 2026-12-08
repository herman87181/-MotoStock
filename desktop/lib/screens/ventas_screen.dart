import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../api/models.dart';
import '../state/app_state.dart';
import '../theme.dart';
import '../utils/archivos.dart';
import '../widgets/comunes.dart';
import 'devolucion_dialog.dart';

class PantallaVentas extends StatefulWidget {
  const PantallaVentas({super.key, required this.state});

  final AppState state;

  @override
  State<PantallaVentas> createState() => _PantallaVentasState();
}

class _PantallaVentasState extends State<PantallaVentas> {
  List<VentaResumen> _ventas = const [];
  Venta? _seleccionada;
  bool _soloHoy = true;
  bool _cargando = true;
  bool _cargandoDetalle = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _cargar();
  }

  (String, String)? get _rango {
    if (!_soloHoy) return null;
    final lima = DateTime.now().toUtc().subtract(const Duration(hours: 5));
    final inicio = DateTime.utc(lima.year, lima.month, lima.day, 5);
    final fin = inicio.add(const Duration(days: 1));
    return (inicio.toIso8601String(), fin.toIso8601String());
  }

  Future<void> _cargar() async {
    setState(() {
      _cargando = true;
      _error = null;
    });
    try {
      final rango = _rango;
      final ventas = await widget.state.servicio.ventas(
        desde: rango?.$1,
        hasta: rango?.$2,
      );
      if (!mounted) return;
      setState(() {
        _ventas = ventas;
        _cargando = false;
        if (_seleccionada != null &&
            !ventas.any((venta) => venta.id == _seleccionada!.id)) {
          _seleccionada = null;
        }
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _error = mensajeDeError(error);
        _cargando = false;
      });
    }
  }

  Future<void> _abrir(VentaResumen resumen) async {
    setState(() => _cargandoDetalle = true);
    try {
      final venta = await widget.state.servicio.venta(resumen.id);
      if (!mounted) return;
      setState(() {
        _seleccionada = venta;
        _cargandoDetalle = false;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() => _cargandoDetalle = false);
      mostrarSnack(context, mensajeDeError(error), error: true);
    }
  }

  Future<void> _comprobante(Venta venta) async {
    try {
      final bytes = await widget.state.servicio.comprobantePdf(venta.id);
      final ruta = await guardarBytes(
        'comprobante-${venta.codigoVenta}.pdf',
        bytes,
      );
      if (mounted) mostrarSnack(context, 'Comprobante guardado en $ruta');
    } catch (error) {
      if (mounted) mostrarSnack(context, mensajeDeError(error), error: true);
    }
  }

  Future<void> _devolver(Venta venta) async {
    final registrada = await showDialog<bool>(
      context: context,
      builder: (contexto) =>
          DialogoDevolucion(state: widget.state, venta: venta),
    );
    if (registrada != true) return;
    await _abrir(
      VentaResumen(
        id: venta.id,
        codigoVenta: venta.codigoVenta,
        fecha: venta.fecha,
        estado: venta.estado,
        totalCentimos: venta.totalCentimos,
        unidades: venta.detalles.fold(0, (t, d) => t + d.cantidad),
        metodos: const [],
      ),
    );
    await _cargar();
    if (mounted) mostrarSnack(context, 'Devolución registrada.');
  }

  Future<void> _anular(Venta venta) async {
    final ok = await confirmar(
      context,
      titulo: 'Anular venta ${venta.codigoVenta}',
      mensaje:
          'Se devolverá el stock de todas las líneas y se registrarán los '
          'reembolsos por los montos pagados. Esta acción no elimina la venta.',
      accion: 'Anular venta',
    );
    if (!ok) return;
    try {
      await widget.state.servicio.anularVenta(
        venta: venta,
        motivo: 'Anulación solicitada desde escritorio',
      );
      await _abrir(
        VentaResumen(
          id: venta.id,
          codigoVenta: venta.codigoVenta,
          fecha: venta.fecha,
          estado: venta.estado,
          totalCentimos: venta.totalCentimos,
          unidades: venta.detalles.fold(0, (t, d) => t + d.cantidad),
          metodos: const [],
        ),
      );
      await _cargar();
      if (mounted) mostrarSnack(context, 'Venta anulada con reembolsos.');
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
                      'Ventas',
                      style: Theme.of(context).textTheme.headlineSmall
                          ?.copyWith(fontWeight: FontWeight.w800),
                    ),
                    const Text(
                      'Historial de ventas confirmadas y sus comprobantes.',
                      style: TextStyle(color: textoSuave),
                    ),
                  ],
                ),
              ),
              SegmentedButton<bool>(
                segments: const [
                  ButtonSegment(value: true, label: Text('Hoy')),
                  ButtonSegment(value: false, label: Text('Todas')),
                ],
                selected: {_soloHoy},
                onSelectionChanged: (valor) {
                  setState(() => _soloHoy = valor.first);
                  _cargar();
                },
              ),
              const SizedBox(width: 10),
              IconButton(
                tooltip: 'Actualizar',
                onPressed: _cargar,
                icon: const Icon(Icons.refresh),
              ),
            ],
          ),
          const SizedBox(height: 16),
          if (_cargando)
            const Cargando(mensaje: 'Cargando ventas…')
          else if (_error != null)
            MensajeVacio(
              titulo: 'No se pudieron cargar las ventas',
              detalle: _error,
              icono: Icons.cloud_off,
              accion: FilledButton.icon(
                onPressed: _cargar,
                icon: const Icon(Icons.refresh),
                label: const Text('Reintentar'),
              ),
            )
          else
            LayoutBuilder(
              builder: (context, restricciones) {
                final lista = _ListaVentas(
                  ventas: _ventas,
                  seleccionada: _seleccionada?.id,
                  alSeleccionar: _abrir,
                );
                final detalle = _DetalleVenta(
                  venta: _seleccionada,
                  cargando: _cargandoDetalle,
                  autoridad: widget.state.tieneAutoridad,
                  alComprobante: _comprobante,
                  alAnular: _anular,
                  alDevolver: _devolver,
                );
                if (restricciones.maxWidth < 980) {
                  return Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [lista, const SizedBox(height: 14), detalle],
                  );
                }
                return Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Expanded(flex: 3, child: lista),
                    const SizedBox(width: 14),
                    Expanded(flex: 2, child: detalle),
                  ],
                );
              },
            ),
        ],
      ),
    );
  }
}

class _ListaVentas extends StatelessWidget {
  const _ListaVentas({
    required this.ventas,
    required this.seleccionada,
    required this.alSeleccionar,
  });

  final List<VentaResumen> ventas;
  final String? seleccionada;
  final void Function(VentaResumen) alSeleccionar;

  @override
  Widget build(BuildContext context) {
    final formato = DateFormat('dd/MM/yyyy HH:mm');
    return Tarjeta(
      titulo: '${ventas.length} venta(s)',
      child: ventas.isEmpty
          ? const MensajeVacio(
              titulo: 'Sin ventas en el rango',
              detalle: 'Registra una venta desde Punto de venta.',
              icono: Icons.receipt_long_outlined,
            )
          : Column(
              children: [
                for (final venta in ventas) ...[
                  const Divider(height: 1),
                  InkWell(
                    onTap: () => alSeleccionar(venta),
                    borderRadius: BorderRadius.circular(8),
                    child: Container(
                      decoration: BoxDecoration(
                        color: venta.id == seleccionada
                            ? verdeClaro
                            : Colors.transparent,
                        borderRadius: BorderRadius.circular(8),
                      ),
                      padding: const EdgeInsets.symmetric(
                        horizontal: 6,
                        vertical: 10,
                      ),
                      child: Row(
                        children: [
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  venta.codigoVenta,
                                  style: const TextStyle(
                                    fontWeight: FontWeight.w700,
                                  ),
                                ),
                                Text(
                                  formato.format(venta.fecha.toLocal()),
                                  style: const TextStyle(
                                    fontSize: 12,
                                    color: textoSuave,
                                  ),
                                ),
                              ],
                            ),
                          ),
                          Column(
                            crossAxisAlignment: CrossAxisAlignment.end,
                            children: [
                              Text(
                                soles(venta.totalCentimos),
                                style: const TextStyle(
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                              Text(
                                '${venta.unidades} und · ${venta.metodos.join(', ')}',
                                style: const TextStyle(
                                  fontSize: 11,
                                  color: textoSuave,
                                ),
                              ),
                            ],
                          ),
                          const SizedBox(width: 10),
                          EtiquetaEstado(
                            texto: etiquetaVenta(venta.estado),
                            color: venta.estado == 'CONFIRMADA'
                                ? verdeMotoStock
                                : const Color(0xFF6B7280),
                          ),
                        ],
                      ),
                    ),
                  ),
                ],
              ],
            ),
    );
  }
}

class _DetalleVenta extends StatelessWidget {
  const _DetalleVenta({
    required this.venta,
    required this.cargando,
    required this.autoridad,
    required this.alComprobante,
    required this.alAnular,
    required this.alDevolver,
  });

  final Venta? venta;
  final bool cargando;
  final bool autoridad;
  final void Function(Venta) alComprobante;
  final void Function(Venta) alAnular;
  final void Function(Venta) alDevolver;

  @override
  Widget build(BuildContext context) {
    if (cargando) return const Tarjeta(child: Cargando(mensaje: 'Abriendo…'));
    if (venta == null) {
      return const Tarjeta(
        child: MensajeVacio(
          titulo: 'Selecciona una venta',
          detalle: 'Verás el detalle, pagos y comprobante.',
          icono: Icons.receipt_long_outlined,
        ),
      );
    }
    final formato = DateFormat('dd/MM/yyyy HH:mm');
    // Con devoluciones parciales el servidor exige completar como devolución.
    final puedeAnular = autoridad && venta!.estado == 'CONFIRMADA';
    final puedeDevolver =
        autoridad &&
        (venta!.estado == 'CONFIRMADA' || venta!.estado == 'DEVUELTA_PARCIAL');
    return Tarjeta(
      titulo: 'Detalle',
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
                      venta!.codigoVenta,
                      style: const TextStyle(
                        fontSize: 18,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                    Text(
                      formato.format(venta!.fecha.toLocal()),
                      style: const TextStyle(color: textoSuave, fontSize: 12),
                    ),
                  ],
                ),
              ),
              EtiquetaEstado(
                texto: etiquetaVenta(venta!.estado),
                color: venta!.estado == 'CONFIRMADA'
                    ? verdeMotoStock
                    : const Color(0xFF6B7280),
              ),
            ],
          ),
          const Divider(height: 22),
          for (final detalle in venta!.detalles)
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 4),
              child: Row(
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(detalle.nombreProducto),
                        Text(
                          '${detalle.cantidad} × ${soles(detalle.precioUnitarioCentimos)}',
                          style: const TextStyle(
                            fontSize: 11,
                            color: textoSuave,
                          ),
                        ),
                      ],
                    ),
                  ),
                  Text(
                    soles(detalle.totalCentimos),
                    style: const TextStyle(fontWeight: FontWeight.w600),
                  ),
                ],
              ),
            ),
          const Divider(height: 22),
          _linea('Subtotal', soles(venta!.subtotalCentimos)),
          _linea('Descuento', '- ${soles(venta!.descuentoCentimos)}'),
          _linea('Total', soles(venta!.totalCentimos), fuerte: true),
          const SizedBox(height: 10),
          const Text(
            'Pagos',
            style: TextStyle(fontWeight: FontWeight.w700, fontSize: 13),
          ),
          for (final pago in venta!.pagos)
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 3),
              child: Row(
                children: [
                  Expanded(child: Text(pago.metodo)),
                  Text(
                    pago.vueltoCentimos != null
                        ? '${soles(pago.importeCentimos)} · vuelto ${soles(pago.vueltoCentimos!)}'
                        : soles(pago.importeCentimos),
                    style: const TextStyle(fontSize: 12),
                  ),
                ],
              ),
            ),
          const SizedBox(height: 16),
          Wrap(
            spacing: 10,
            runSpacing: 10,
            children: [
              FilledButton.tonalIcon(
                onPressed: () => alComprobante(venta!),
                icon: const Icon(Icons.picture_as_pdf_outlined),
                label: const Text('Comprobante PDF'),
              ),
              if (puedeDevolver)
                OutlinedButton.icon(
                  onPressed: () => alDevolver(venta!),
                  icon: const Icon(Icons.assignment_return_outlined),
                  label: const Text('Devolver productos'),
                ),
              if (puedeAnular)
                OutlinedButton.icon(
                  onPressed: () => alAnular(venta!),
                  icon: const Icon(Icons.undo),
                  label: const Text('Anular y devolver'),
                ),
            ],
          ),
          if (!autoridad)
            const Padding(
              padding: EdgeInsets.only(top: 10),
              child: Text(
                'Sin autoridad comercial: solo consulta y descarga.',
                style: TextStyle(fontSize: 11, color: Color(0xFF9A6A00)),
              ),
            ),
        ],
      ),
    );
  }

  Widget _linea(String etiqueta, String valor, {bool fuerte = false}) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 2),
      child: Row(
        children: [
          Expanded(
            child: Text(
              etiqueta,
              style: TextStyle(
                fontWeight: fuerte ? FontWeight.w700 : FontWeight.w500,
              ),
            ),
          ),
          Text(
            valor,
            style: TextStyle(
              fontWeight: fuerte ? FontWeight.w800 : FontWeight.w600,
              fontSize: fuerte ? 18 : 14,
            ),
          ),
        ],
      ),
    );
  }
}
