import 'package:material_ui/material_ui.dart';
import 'package:intl/intl.dart';

import '../datos/repositorio.dart';
import '../estado/app_estado.dart';
import '../modelos.dart';
import '../theme.dart';
import '../widgets/comunes.dart';

class PantallaMovimientos extends StatefulWidget {
  const PantallaMovimientos({super.key, required this.state});

  final AppState state;

  @override
  State<PantallaMovimientos> createState() => _PantallaMovimientosState();
}

class _PantallaMovimientosState extends State<PantallaMovimientos> {
  final _buscar = TextEditingController();
  String? _tipo;
  List<KardexItem> _movimientos = const [];
  bool _cargando = true;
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
      final movimientos = await _repo.movimientos(
        buscar: _buscar.text,
        tipo: _tipo,
      );
      if (!mounted) return;
      setState(() {
        _movimientos = movimientos;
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
                      'Movimientos',
                      style: Theme.of(context).textTheme.headlineSmall
                          ?.copyWith(fontWeight: FontWeight.w800),
                    ),
                    const Text(
                      'Kardex general de entradas, salidas y ajustes. Los '
                      'movimientos confirmados no se editan ni se eliminan.',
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
          const SizedBox(height: 16),
          Tarjeta(
            child: Wrap(
              spacing: 12,
              runSpacing: 12,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                SizedBox(
                  width: 320,
                  child: TextField(
                    controller: _buscar,
                    decoration: const InputDecoration(
                      prefixIcon: Icon(Icons.search),
                      labelText: 'Buscar',
                      hintText: 'Producto, código, motivo o proveedor',
                    ),
                    onSubmitted: (_) => _cargar(),
                  ),
                ),
                SizedBox(
                  width: 190,
                  child: DropdownButtonFormField<String?>(
                    initialValue: _tipo,
                    decoration: const InputDecoration(labelText: 'Tipo'),
                    items: const [
                      DropdownMenuItem<String?>(
                        value: null,
                        child: Text('Todos'),
                      ),
                      DropdownMenuItem<String?>(
                        value: 'STOCK_INICIAL',
                        child: Text('Stock inicial'),
                      ),
                      DropdownMenuItem<String?>(
                        value: 'ENTRADA',
                        child: Text('Entrada'),
                      ),
                      DropdownMenuItem<String?>(
                        value: 'SALIDA',
                        child: Text('Salida'),
                      ),
                      DropdownMenuItem<String?>(
                        value: 'AJUSTE',
                        child: Text('Ajuste'),
                      ),
                    ],
                    onChanged: (valor) {
                      setState(() => _tipo = valor);
                      _cargar();
                    },
                  ),
                ),
                FilledButton.tonalIcon(
                  onPressed: _cargar,
                  icon: const Icon(Icons.search),
                  label: const Text('Filtrar'),
                ),
              ],
            ),
          ),
          const SizedBox(height: 16),
          if (_cargando)
            const Cargando(mensaje: 'Cargando movimientos…')
          else if (_error != null)
            MensajeVacio(
              titulo: 'No se pudieron cargar los movimientos',
              detalle: _error,
              icono: Icons.error_outline,
              accion: FilledButton.icon(
                onPressed: _cargar,
                icon: const Icon(Icons.refresh),
                label: const Text('Reintentar'),
              ),
            )
          else if (_movimientos.isEmpty)
            const Tarjeta(
              child: MensajeVacio(
                titulo: 'Sin movimientos',
                detalle: 'Registra una entrada, salida o ajuste en Inventario.',
                icono: Icons.history,
              ),
            )
          else
            Tarjeta(
              titulo: '${_movimientos.length} movimientos',
              child: Column(
                children: [
                  const _CabeceraTabla(),
                  for (final movimiento in _movimientos) ...[
                    const Divider(height: 1),
                    _FilaMovimiento(movimiento: movimiento),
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
          SizedBox(width: 120, child: Text('Fecha', style: estilo)),
          Expanded(flex: 3, child: Text('Producto', style: estilo)),
          SizedBox(width: 120, child: Text('Tipo', style: estilo)),
          SizedBox(
            width: 80,
            child: Text('Cambio', style: estilo, textAlign: TextAlign.right),
          ),
          SizedBox(
            width: 110,
            child: Text('Stock', style: estilo, textAlign: TextAlign.right),
          ),
          Expanded(flex: 3, child: Text('Motivo / proveedor', style: estilo)),
        ],
      ),
    );
  }
}

class _FilaMovimiento extends StatelessWidget {
  const _FilaMovimiento({required this.movimiento});

  final KardexItem movimiento;

  @override
  Widget build(BuildContext context) {
    final formato = DateFormat('dd/MM/yyyy HH:mm');
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 4),
      child: Row(
        children: [
          SizedBox(
            width: 120,
            child: Text(
              formato.format(movimiento.creadoEn.toLocal()),
              style: const TextStyle(fontSize: 12, color: textoSuave),
            ),
          ),
          Expanded(
            flex: 3,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  movimiento.productoNombre,
                  style: const TextStyle(fontWeight: FontWeight.w600),
                  overflow: TextOverflow.ellipsis,
                ),
                Text(
                  movimiento.codigoInterno,
                  style: const TextStyle(fontSize: 11, color: textoSuave),
                ),
              ],
            ),
          ),
          SizedBox(
            width: 120,
            child: Align(
              alignment: Alignment.centerLeft,
              child: EtiquetaEstado(
                texto: etiquetaMovimiento(movimiento.tipo),
                color: movimiento.tipo == 'SALIDA'
                    ? const Color(0xFF9B1C1C)
                    : verdeMotoStock,
              ),
            ),
          ),
          SizedBox(
            width: 80,
            child: Text(
              '${movimiento.cantidad > 0 ? '+' : ''}${movimiento.cantidad}',
              textAlign: TextAlign.right,
              style: TextStyle(
                fontWeight: FontWeight.w700,
                color: movimiento.cantidad >= 0
                    ? verdeMotoStock
                    : const Color(0xFF9B1C1C),
              ),
            ),
          ),
          SizedBox(
            width: 110,
            child: Text(
              '${movimiento.stockAnterior} → ${movimiento.stockResultante}',
              textAlign: TextAlign.right,
              style: const TextStyle(
                fontSize: 12,
                fontFeatures: [FontFeature.tabularFigures()],
              ),
            ),
          ),
          Expanded(
            flex: 3,
            child: Padding(
              padding: const EdgeInsets.only(left: 12),
              child: Text(
                [
                  if (movimiento.motivo != null) movimiento.motivo!,
                  if (movimiento.proveedor != null)
                    'Proveedor: ${movimiento.proveedor}',
                ].join(' · '),
                style: const TextStyle(fontSize: 12, color: textoSuave),
                overflow: TextOverflow.ellipsis,
              ),
            ),
          ),
        ],
      ),
    );
  }
}
