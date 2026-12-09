import 'package:material_ui/material_ui.dart';
import 'package:intl/intl.dart';

import '../datos/repositorio.dart';
import '../estado/app_estado.dart';
import '../modelos.dart';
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

class _PantallaInicioState extends State<PantallaInicio> {
  ResumenInventario? _resumen;
  List<InventarioItem> _alertas = const [];
  List<KardexItem> _ultimos = const [];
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
      final resumen = await _repo.resumen();
      final alertas = await _repo.alertasStock();
      final ultimos = await _repo.movimientos(limite: 6);
      if (!mounted) return;
      setState(() {
        _resumen = resumen;
        _alertas = alertas;
        _ultimos = ultimos;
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
    if (_cargando) return const Cargando(mensaje: 'Leyendo el inventario…');
    if (_error != null) {
      return Center(
        child: MensajeVacio(
          titulo: 'No se pudo cargar el inicio',
          detalle: _error,
          icono: Icons.error_outline,
          accion: FilledButton.icon(
            onPressed: _cargar,
            icon: const Icon(Icons.refresh),
            label: const Text('Reintentar'),
          ),
        ),
      );
    }
    final resumen = _resumen!;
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
                      'Inicio',
                      style: Theme.of(context).textTheme.headlineSmall
                          ?.copyWith(fontWeight: FontWeight.w800),
                    ),
                    const Text(
                      'Resumen del inventario de tu negocio.',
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
          const SizedBox(height: 18),
          Wrap(
            spacing: 14,
            runSpacing: 14,
            children: [
              _Metrica(
                titulo: 'Productos activos',
                valor: '${resumen.productosActivos}',
                detalle: '${resumen.categoriasActivas} categorías activas',
                icono: Icons.inventory_2_outlined,
                destacado: true,
              ),
              _Metrica(
                titulo: 'Unidades en stock',
                valor: '${resumen.unidadesTotales}',
                detalle: '${resumen.productosTotales} productos registrados',
                icono: Icons.warehouse_outlined,
              ),
              _Metrica(
                titulo: 'Valor del inventario',
                valor: soles(resumen.valorCentimos),
                detalle: 'Precio de venta × existencias',
                icono: Icons.payments_outlined,
              ),
              _Metrica(
                titulo: 'Alertas de stock',
                valor: '${resumen.stockBajo}',
                detalle: '${resumen.agotados} productos agotados',
                icono: Icons.warning_amber_outlined,
              ),
            ],
          ),
          const SizedBox(height: 18),
          LayoutBuilder(
            builder: (context, restricciones) {
              final izquierda = _PanelAlertas(
                alertas: _alertas,
                alVerInventario: () => widget.alNavegar(3),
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
                          onPressed: () => widget.alNavegar(1),
                          icon: const Icon(Icons.add),
                          label: const Text('Nuevo producto'),
                        ),
                        OutlinedButton.icon(
                          onPressed: () => widget.alNavegar(3),
                          icon: const Icon(Icons.move_to_inbox_outlined),
                          label: const Text('Entrada de mercadería'),
                        ),
                        OutlinedButton.icon(
                          onPressed: () => widget.alNavegar(2),
                          icon: const Icon(Icons.category_outlined),
                          label: const Text('Categorías'),
                        ),
                        OutlinedButton.icon(
                          onPressed: () => widget.alNavegar(4),
                          icon: const Icon(Icons.history_outlined),
                          label: const Text('Movimientos'),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 14),
                  _PanelUltimos(movimientos: _ultimos),
                ],
              );
              if (restricciones.maxWidth < 900) {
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
      width: destacado ? 300 : 250,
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
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                alerta.nombre,
                                overflow: TextOverflow.ellipsis,
                              ),
                              Text(
                                alerta.codigoInterno,
                                style: const TextStyle(
                                  fontSize: 11,
                                  color: textoSuave,
                                ),
                              ),
                            ],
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

class _PanelUltimos extends StatelessWidget {
  const _PanelUltimos({required this.movimientos});

  final List<KardexItem> movimientos;

  @override
  Widget build(BuildContext context) {
    final formato = DateFormat('dd/MM HH:mm');
    return Tarjeta(
      titulo: 'Últimos movimientos',
      child: movimientos.isEmpty
          ? const Text(
              'Aún no hay movimientos de inventario.',
              style: TextStyle(color: textoSuave),
            )
          : Column(
              children: [
                for (final movimiento in movimientos)
                  Padding(
                    padding: const EdgeInsets.symmetric(vertical: 7),
                    child: Row(
                      children: [
                        Icon(
                          movimiento.cantidad >= 0
                              ? Icons.arrow_downward
                              : Icons.arrow_upward,
                          size: 17,
                          color: movimiento.cantidad >= 0
                              ? verdeMotoStock
                              : const Color(0xFF9B1C1C),
                        ),
                        const SizedBox(width: 9),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                movimiento.productoNombre,
                                overflow: TextOverflow.ellipsis,
                                style: const TextStyle(fontSize: 13),
                              ),
                              Text(
                                '${etiquetaMovimiento(movimiento.tipo)} · '
                                '${formato.format(movimiento.creadoEn.toLocal())}',
                                style: const TextStyle(
                                  fontSize: 11,
                                  color: textoSuave,
                                ),
                              ),
                            ],
                          ),
                        ),
                        Text(
                          '${movimiento.cantidad > 0 ? '+' : ''}'
                          '${movimiento.cantidad}',
                          style: const TextStyle(
                            fontWeight: FontWeight.w700,
                            fontSize: 13,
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
