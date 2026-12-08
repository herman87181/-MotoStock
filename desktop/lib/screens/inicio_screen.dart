import 'package:material_ui/material_ui.dart';

import '../api/models.dart';
import '../state/app_state.dart';
import '../state/recarga_por_avisos.dart';
import '../theme.dart';
import '../widgets/comunes.dart';

class PantallaInicio extends StatefulWidget {
  const PantallaInicio({
    super.key,
    required this.state,
    required this.alNavegar,
  });

  final AppState state;
  final void Function(int) alNavegar;

  @override
  State<PantallaInicio> createState() => _PantallaInicioState();
}

class _PantallaInicioState extends State<PantallaInicio>
    with RecargaPorAvisos<PantallaInicio> {
  ReporteDiario? _reporte;
  List<InventarioItem> _alertas = const [];
  bool _cargando = true;
  String? _error;

  String get _hoyLima {
    final lima = DateTime.now().toUtc().subtract(const Duration(hours: 5));
    return '${lima.year.toString().padLeft(4, '0')}-'
        '${lima.month.toString().padLeft(2, '0')}-'
        '${lima.day.toString().padLeft(2, '0')}';
  }

  @override
  void initState() {
    super.initState();
    _cargar();
    escucharAvisos();
  }

  @override
  AppState get estadoApp => widget.state;

  @override
  Future<void> recargar() => _cargar();

  @override
  void dispose() {
    dejarDeEscucharAvisos();
    super.dispose();
  }

  Future<void> _cargar() async {
    setState(() {
      _cargando = true;
      _error = null;
    });
    try {
      final reporte = await widget.state.servicio.reporteDiario(_hoyLima);
      final alertas = await widget.state.servicio.alertasStock();
      if (!mounted) return;
      setState(() {
        _reporte = reporte;
        _alertas = alertas;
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

  @override
  Widget build(BuildContext context) {
    if (_cargando) return const Cargando(mensaje: 'Leyendo el día…');
    if (_error != null) {
      return Center(
        child: MensajeVacio(
          titulo: 'No se pudo cargar el inicio',
          detalle: _error,
          icono: Icons.cloud_off,
          accion: FilledButton.icon(
            onPressed: _cargar,
            icon: const Icon(Icons.refresh),
            label: const Text('Reintentar'),
          ),
        ),
      );
    }
    final reporte = _reporte!;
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
                      'Resumen de hoy',
                      style: Theme.of(context).textTheme.headlineSmall
                          ?.copyWith(fontWeight: FontWeight.w800),
                    ),
                    Text(
                      'Fecha de negocio ${reporte.fecha} (Lima)',
                      style: const TextStyle(color: textoSuave),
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
          if (!estado.tieneAutoridad) ...[
            const SizedBox(height: 14),
            Aviso(
              texto:
                  'Esta PC no tiene la autoridad comercial '
                  '(${etiquetaControl(estado.estadoControl)}). '
                  'Puedes consultar, pero no vender ni modificar stock.',
              esError: true,
            ),
          ],
          const SizedBox(height: 18),
          Wrap(
            spacing: 14,
            runSpacing: 14,
            children: [
              _Metrica(
                titulo: 'Neto del día',
                valor: soles(reporte.netoCentimos),
                detalle:
                    'Cobrado ${soles(reporte.cobradoCentimos)} · '
                    'Reembolsado ${soles(reporte.reembolsadoCentimos)}',
                destacado: true,
                icono: Icons.payments_outlined,
              ),
              _Metrica(
                titulo: 'Ventas confirmadas',
                valor: '${reporte.ventasConfirmadas}',
                detalle: '${reporte.unidadesVendidas} unidades vendidas',
                icono: Icons.receipt_long_outlined,
              ),
              _Metrica(
                titulo: 'Importe bruto',
                valor: soles(reporte.importeBrutoCentimos),
                detalle: 'Descuentos ${soles(reporte.descuentosCentimos)}',
                icono: Icons.trending_up,
              ),
              _Metrica(
                titulo: 'Stock por revisar',
                valor: '${_alertas.length}',
                detalle: 'Productos agotados o bajo mínimo',
                icono: Icons.warning_amber_outlined,
              ),
            ],
          ),
          const SizedBox(height: 18),
          LayoutBuilder(
            builder: (context, restricciones) {
              final ancho = restricciones.maxWidth;
              final izquierda = _PanelAlertas(
                alertas: _alertas,
                alVerInventario: () => widget.alNavegar(4),
              );
              final derecha = Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Tarjeta(
                    titulo: 'Acciones rápidas',
                    child: Wrap(
                      spacing: 10,
                      runSpacing: 10,
                      children: [
                        FilledButton.icon(
                          onPressed: estado.tieneAutoridad
                              ? () => widget.alNavegar(1)
                              : null,
                          icon: const Icon(Icons.point_of_sale),
                          label: const Text('Nueva venta'),
                        ),
                        OutlinedButton.icon(
                          onPressed: () => widget.alNavegar(2),
                          icon: const Icon(Icons.inventory_2_outlined),
                          label: const Text('Catálogo'),
                        ),
                        OutlinedButton.icon(
                          onPressed: () => widget.alNavegar(3),
                          icon: const Icon(Icons.receipt_long_outlined),
                          label: const Text('Ventas'),
                        ),
                        OutlinedButton.icon(
                          onPressed: () => widget.alNavegar(6),
                          icon: const Icon(Icons.devices_outlined),
                          label: const Text('Control'),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 14),
                  _PanelPagos(reporte: reporte),
                  const SizedBox(height: 14),
                  _PanelControl(estado: estado),
                ],
              );
              if (ancho < 900) {
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [izquierda, const SizedBox(height: 14), derecha],
                );
              }
              return Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Expanded(flex: 3, child: izquierda),
                  const SizedBox(width: 14),
                  Expanded(flex: 2, child: derecha),
                ],
              );
            },
          ),
        ],
      ),
    );
  }
}

class _Metrica extends StatelessWidget {
  const _Metrica({
    required this.titulo,
    required this.valor,
    required this.detalle,
    required this.icono,
    this.destacado = false,
  });

  final String titulo;
  final String valor;
  final String detalle;
  final IconData icono;
  final bool destacado;

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      width: destacado ? 320 : 230,
      child: Card(
        child: Padding(
          padding: const EdgeInsets.all(18),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Container(
                padding: const EdgeInsets.all(10),
                decoration: BoxDecoration(
                  color: verdeClaro,
                  borderRadius: BorderRadius.circular(10),
                ),
                child: Icon(icono, color: verdeMotoStock),
              ),
              const SizedBox(width: 14),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      titulo,
                      style: const TextStyle(fontSize: 12, color: textoSuave),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      valor,
                      style: TextStyle(
                        fontSize: destacado ? 24 : 20,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      detalle,
                      style: const TextStyle(fontSize: 11, color: textoSuave),
                    ),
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

class _PanelAlertas extends StatelessWidget {
  const _PanelAlertas({required this.alertas, required this.alVerInventario});

  final List<InventarioItem> alertas;
  final VoidCallback alVerInventario;

  @override
  Widget build(BuildContext context) {
    final visibles = alertas.take(8).toList();
    return Tarjeta(
      titulo: 'Alertas de stock',
      acciones: [
        TextButton(
          onPressed: alVerInventario,
          child: const Text('Ver inventario'),
        ),
      ],
      child: visibles.isEmpty
          ? const Padding(
              padding: EdgeInsets.symmetric(vertical: 18),
              child: Row(
                children: [
                  Icon(Icons.check_circle_outline, color: verdeMotoStock),
                  SizedBox(width: 10),
                  Expanded(
                    child: Text('Sin alertas: el stock está bajo control.'),
                  ),
                ],
              ),
            )
          : Column(
              children: [
                for (final alerta in visibles)
                  Padding(
                    padding: const EdgeInsets.symmetric(vertical: 8),
                    child: Row(
                      children: [
                        Icon(
                          alerta.agotado
                              ? Icons.error_outline
                              : Icons.warning_amber_outlined,
                          size: 18,
                          color: alerta.agotado
                              ? const Color(0xFF9B1C1C)
                              : const Color(0xFF9A6A00),
                        ),
                        const SizedBox(width: 10),
                        Expanded(
                          child: Text(
                            alerta.nombre,
                            overflow: TextOverflow.ellipsis,
                          ),
                        ),
                        const SizedBox(width: 8),
                        Text(
                          alerta.agotado
                              ? 'Agotado'
                              : '${alerta.stockActual} / mín ${alerta.stockMinimo ?? '—'}',
                          style: TextStyle(
                            fontSize: 12,
                            fontWeight: FontWeight.w600,
                            color: alerta.agotado
                                ? const Color(0xFF9B1C1C)
                                : const Color(0xFF9A6A00),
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

class _PanelPagos extends StatelessWidget {
  const _PanelPagos({required this.reporte});

  final ReporteDiario reporte;

  @override
  Widget build(BuildContext context) {
    return Tarjeta(
      titulo: 'Cobros por medio',
      child: reporte.metodos.isEmpty
          ? const Text(
              'Aún no hay cobros en la fecha de hoy.',
              style: TextStyle(color: textoSuave),
            )
          : Column(
              children: [
                for (final metodo in reporte.metodos)
                  Padding(
                    padding: const EdgeInsets.symmetric(vertical: 6),
                    child: Row(
                      children: [
                        Expanded(child: Text(metodo.metodo)),
                        Text(
                          soles(metodo.netoCentimos),
                          style: const TextStyle(fontWeight: FontWeight.w700),
                        ),
                      ],
                    ),
                  ),
              ],
            ),
    );
  }
}

class _PanelControl extends StatelessWidget {
  const _PanelControl({required this.estado});

  final AppState estado;

  @override
  Widget build(BuildContext context) {
    final control = estado.sesion?.control;
    return Tarjeta(
      titulo: 'Autoridad comercial',
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Icon(
                estado.tieneAutoridad
                    ? Icons.verified_user
                    : Icons.gpp_maybe_outlined,
                color: estado.tieneAutoridad
                    ? verdeMotoStock
                    : const Color(0xFF9A6A00),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  estado.tieneAutoridad
                      ? 'Esta PC puede vender y modificar stock.'
                      : 'Solo lectura hasta recuperar el control.',
                  style: const TextStyle(fontSize: 13),
                ),
              ),
            ],
          ),
          const SizedBox(height: 10),
          Text(
            'Estado: ${etiquetaControl(control?.estado ?? 'SIN_SESION')} · '
            'versión ${control?.versionControl ?? 0}',
            style: const TextStyle(fontSize: 12, color: textoSuave),
          ),
        ],
      ),
    );
  }
}
