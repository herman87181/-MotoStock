import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import '../api/api_exception.dart';
import '../api/models.dart';
import '../api/servicio.dart';
import '../state/diario_ventas.dart';
import '../state/lector_remoto.dart';
import '../state/app_state.dart';
import '../theme.dart';
import '../widgets/comunes.dart';

class _CarritoItem {
  _CarritoItem(this.producto);

  final Producto producto;
  int cantidad = 1;

  int get subtotal => producto.precioVentaCentimos * cantidad;
}

class _PagoBorrador {
  _PagoBorrador({
    required this.metodo,
    required this.importeCentimos,
    this.recibidoCentimos,
  });

  final String metodo;
  final int importeCentimos;
  final int? recibidoCentimos;

  int? get vuelto {
    if (metodo != 'EFECTIVO' || recibidoCentimos == null) return null;
    return recibidoCentimos! - importeCentimos;
  }
}

class PantallaPos extends StatefulWidget {
  const PantallaPos({super.key, required this.state});

  final AppState state;

  @override
  State<PantallaPos> createState() => _PantallaPosState();
}

class _PantallaPosState extends State<PantallaPos> {
  final _busqueda = TextEditingController();
  final _focoBusqueda = FocusNode();
  final _descuento = TextEditingController(text: '0.00');
  final List<_CarritoItem> _items = [];
  final List<_PagoBorrador> _pagos = [];
  List<Producto> _resultados = const [];
  bool _buscando = false;
  bool _registrando = false;
  bool _confirmarCero = false;
  VentaPendiente? _pendiente;
  String? _motivoPendiente;
  bool _verificando = false;
  String? _error;
  String? _mensaje;

  /// Carrito local único: identifica la sesión de escáner remoto (docs/06).
  String _carritoId = nuevoCarrito();
  late final LectorRemoto _lector;

  @override
  void initState() {
    super.initState();
    _lector = LectorRemoto(
      canal: widget.state.tiempoReal,
      resolver: _resolverLectura,
    );
    _lector.cambios.listen((_) {
      if (mounted) setState(() {});
    });
    _cargarPendiente();
  }

  /// Lectura del móvil: se agrega al carrito como si se escaneara aquí. No
  /// vende ni toca stock; el resultado vuelve al móvil como ACK.
  Future<ResultadoLectura> _resolverLectura(
    String codigo,
    String formato,
  ) async {
    if (_pendiente != null || _registrando) {
      return const ResultadoLectura(
        'ERROR',
        mensaje: 'La PC está confirmando una venta.',
      );
    }
    Producto? producto;
    try {
      producto = await widget.state.servicio.buscarCodigo(codigo);
    } on ApiException catch (error) {
      if (error.codigo != 'CODIGO_DESCONOCIDO' && error.status != 404) {
        return ResultadoLectura('ERROR', mensaje: error.mensaje);
      }
    }
    if (!mounted) return const ResultadoLectura('ERROR');
    if (producto == null) {
      setState(() => _error = 'Código no registrado: $codigo');
      return const ResultadoLectura(
        'DESCONOCIDO',
        mensaje: 'Código no registrado.',
      );
    }
    if (!producto.activo) {
      setState(() => _error = '${producto!.nombre} está inactivo.');
      return ResultadoLectura('INACTIVO', productoId: producto.id);
    }
    final enCarrito = _buscarItem(producto.id)?.cantidad ?? 0;
    if (enCarrito + 1 > producto.stockActual) {
      setState(() => _error = 'No hay más stock de ${producto!.nombre}.');
      return ResultadoLectura(
        'STOCK_INSUFICIENTE',
        productoId: producto.id,
        mensaje: 'Stock disponible: ${producto.stockActual}.',
      );
    }
    _agregar(producto);
    return ResultadoLectura(
      'ACEPTADO',
      productoId: producto.id,
      mensaje: producto.nombre,
    );
  }

  void _alternarLector() {
    if (_lector.abierto) {
      _lector.detener();
    } else {
      _lector.iniciar(_carritoId);
    }
    setState(() {});
  }

  Future<void> _cargarPendiente() async {
    final pendiente = await widget.state.diarioVentas.pendiente();
    if (!mounted || pendiente == null) return;
    setState(() {
      _pendiente = pendiente;
      _motivoPendiente =
          'Quedó una venta sin confirmar de una sesión anterior.';
    });
  }

  @override
  void dispose() {
    _lector.olvidarCarrito();
    _lector.cerrar();
    _busqueda.dispose();
    _focoBusqueda.dispose();
    _descuento.dispose();
    super.dispose();
  }

  int get _subtotal => _items.fold(0, (total, item) => total + item.subtotal);

  int get _descuentoCentimos => centimosDesdeTexto(_descuento.text) ?? 0;

  int get _total {
    final total = _subtotal - _descuentoCentimos;
    return total < 0 ? 0 : total;
  }

  int get _pagado =>
      _pagos.fold(0, (total, pago) => total + pago.importeCentimos);

  int get _restante => _total - _pagado;

  bool get _puedeConfirmar {
    if (_items.isEmpty || _registrando || _pendiente != null) return false;
    if (!widget.state.tieneAutoridad) return false;
    if (_descuentoCentimos > _subtotal) return false;
    if (_total == 0) return _confirmarCero;
    return _restante == 0;
  }

  Future<void> _buscar() async {
    final texto = _busqueda.text.trim();
    if (texto.isEmpty) return;
    setState(() {
      _buscando = true;
      _error = null;
    });
    try {
      try {
        final producto = await widget.state.servicio.buscarCodigo(texto);
        if (producto != null) {
          _agregar(producto);
          _busqueda.clear();
          if (mounted) {
            setState(() {
              _resultados = const [];
              _buscando = false;
            });
          }
          return;
        }
      } on ApiException catch (error) {
        if (error.codigo != 'CODIGO_DESCONOCIDO') rethrow;
      }
      final lista = await widget.state.servicio.productos(
        buscar: texto,
        activo: true,
      );
      if (!mounted) return;
      setState(() {
        _resultados = lista;
        _buscando = false;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _error = mensajeDeError(error);
        _buscando = false;
      });
    }
  }

  _CarritoItem? _buscarItem(String productoId) {
    for (final item in _items) {
      if (item.producto.id == productoId) return item;
    }
    return null;
  }

  void _agregar(Producto producto) {
    if (producto.stockActual <= 0) {
      setState(() => _error = 'Sin stock disponible para ${producto.nombre}.');
      return;
    }
    final existente = _buscarItem(producto.id);
    setState(() {
      _error = null;
      if (existente == null) {
        _items.add(_CarritoItem(producto));
      } else if (existente.cantidad < producto.stockActual) {
        existente.cantidad += 1;
      } else {
        _error = 'No hay más stock de ${producto.nombre}.';
      }
      _mensaje = null;
    });
  }

  void _cambiarCantidad(_CarritoItem item, int delta) {
    setState(() {
      final nueva = item.cantidad + delta;
      if (nueva <= 0) {
        _items.remove(item);
      } else if (nueva > item.producto.stockActual) {
        _error = 'Stock máximo: ${item.producto.stockActual}.';
      } else {
        item.cantidad = nueva;
        _error = null;
      }
    });
  }

  void _quitar(_CarritoItem item) {
    setState(() => _items.remove(item));
  }

  Future<void> _abrirPago() async {
    if (_restante <= 0) return;
    await showDialog<void>(
      context: context,
      builder: (contexto) => _DialogoPago(
        restante: _restante,
        alAgregar: (metodo, importe, recibido) {
          setState(() {
            _pagos.add(
              _PagoBorrador(
                metodo: metodo,
                importeCentimos: importe,
                recibidoCentimos: recibido,
              ),
            );
          });
        },
      ),
    );
  }

  Future<void> _confirmar() async {
    if (!_puedeConfirmar) return;
    if (_total == 0 && !_confirmarCero) return;
    // docs/06: cerrar la sesión de escaneo antes de confirmar, para que ninguna
    // lectura en tránsito cambie el carrito que se está cobrando.
    if (_lector.abierto) _lector.detener('VENTA_EN_CONFIRMACION');
    setState(() {
      _registrando = true;
      _error = null;
    });
    final cuerpo = Servicio.cuerpoVenta(
      lineas: _items
          .map(
            (item) => LineaVenta(
              productoId: item.producto.id,
              nombre: item.producto.nombre,
              codigo: item.producto.codigoInterno,
              cantidad: item.cantidad,
              precioUnitarioCentimos: item.producto.precioVentaCentimos,
              versionProducto: item.producto.version,
            ),
          )
          .toList(),
      descuentoCentimos: _descuentoCentimos,
      pagos: _pagos
          .map(
            (pago) => {
              'metodo': pago.metodo,
              'importe_centimos': pago.importeCentimos,
              'recibido_centimos': ?pago.recibidoCentimos,
            },
          )
          .toList(),
      confirmarTotalCero: _total == 0,
    );
    ResultadoVenta resultado;
    try {
      resultado = await widget.state.diarioVentas.confirmar(
        cuerpo: cuerpo,
        versionControl: widget.state.api.controlVersion,
        generacion: widget.state.api.generacionServidor,
      );
    } catch (error) {
      // No se pudo registrar en el diario local: la venta no se envió.
      if (!mounted) return;
      setState(() {
        _error = 'No se pudo preparar la venta en este equipo: $error';
        _registrando = false;
      });
      return;
    }
    await _aplicarResultado(resultado);
  }

  Future<void> _verificarPendiente() async {
    setState(() {
      _verificando = true;
      _error = null;
    });
    final resultado = await widget.state.diarioVentas.verificar();
    if (!mounted) return;
    setState(() => _verificando = false);
    if (resultado == null) {
      setState(() => _pendiente = null);
      return;
    }
    await _aplicarResultado(resultado);
  }

  Future<void> _descartarPendiente() async {
    final ok = await confirmar(
      context,
      titulo: 'Descartar venta sin verificar',
      mensaje:
          'Solo descarta el registro de este equipo. Si el servidor llegó a '
          'confirmarla, la venta seguirá en el historial de Ventas; revísalo '
          'antes de volver a cobrar.',
      accion: 'Descartar',
    );
    if (!ok) return;
    await widget.state.diarioVentas.descartar();
    if (!mounted) return;
    setState(() {
      _pendiente = null;
      _motivoPendiente = null;
    });
  }

  Future<void> _aplicarResultado(ResultadoVenta resultado) async {
    if (!mounted) return;
    switch (resultado) {
      case VentaConfirmada(:final venta):
        _lector.olvidarCarrito();
        setState(() {
          _carritoId = nuevoCarrito();
          _items.clear();
          _pagos.clear();
          _descuento.text = '0.00';
          _confirmarCero = false;
          _resultados = const [];
          _registrando = false;
          _pendiente = null;
          _motivoPendiente = null;
        });
        await _mostrarVenta(venta);
      case VentaRechazada(:final error):
        if (error.esAutoridad) await widget.state.refrescarControl();
        if (!mounted) return;
        setState(() {
          _error = error.mensaje;
          _registrando = false;
          _pendiente = null;
          _motivoPendiente = null;
        });
      case VentaIncierta(:final pendiente, :final motivo):
        // Se conserva el carrito y se bloquean ventas nuevas hasta verificar.
        setState(() {
          _pendiente = pendiente;
          _motivoPendiente = motivo;
          _registrando = false;
        });
    }
  }

  Future<void> _mostrarVenta(Venta venta) async {
    await showDialog<void>(
      context: context,
      builder: (contexto) => AlertDialog(
        title: const Row(
          children: [
            Icon(Icons.check_circle, color: verdeMotoStock),
            SizedBox(width: 10),
            Text('Venta registrada'),
          ],
        ),
        content: SizedBox(
          width: 420,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                venta.codigoVenta,
                style: const TextStyle(
                  fontSize: 18,
                  fontWeight: FontWeight.w800,
                ),
              ),
              const SizedBox(height: 10),
              for (final detalle in venta.detalles)
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 3),
                  child: Row(
                    children: [
                      Expanded(
                        child: Text(
                          '${detalle.cantidad} × ${detalle.nombreProducto}',
                        ),
                      ),
                      Text(soles(detalle.totalCentimos)),
                    ],
                  ),
                ),
              const Divider(height: 20),
              Row(
                children: [
                  const Expanded(
                    child: Text(
                      'Total',
                      style: TextStyle(fontWeight: FontWeight.w700),
                    ),
                  ),
                  Text(
                    soles(venta.totalCentimos),
                    style: const TextStyle(
                      fontWeight: FontWeight.w800,
                      fontSize: 16,
                    ),
                  ),
                ],
              ),
              for (final pago in venta.pagos)
                Padding(
                  padding: const EdgeInsets.only(top: 6),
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
            ],
          ),
        ),
        actions: [
          FilledButton(
            onPressed: () => Navigator.of(contexto).pop(),
            child: const Text('Listo'),
          ),
        ],
      ),
    );
  }

  /// Atajos del punto de venta. Las teclas de función no chocan con la escritura
  /// ni con los lectores USB, que emulan teclado alfanumérico + Enter.
  Map<ShortcutActivator, VoidCallback> get _atajos => {
    const SingleActivator(LogicalKeyboardKey.f2): () {
      _focoBusqueda.requestFocus();
      _busqueda.selection = TextSelection(
        baseOffset: 0,
        extentOffset: _busqueda.text.length,
      );
    },
    const SingleActivator(LogicalKeyboardKey.f4): () {
      if (_restante > 0 && _items.isNotEmpty) _abrirPago();
    },
    const SingleActivator(LogicalKeyboardKey.f6): () {
      if (_pendiente == null && !_registrando) _alternarLector();
    },
    const SingleActivator(LogicalKeyboardKey.f9): () {
      if (_puedeConfirmar) _confirmar();
    },
    const SingleActivator(LogicalKeyboardKey.escape): () {
      if (_busqueda.text.isNotEmpty || _resultados.isNotEmpty) {
        setState(() {
          _busqueda.clear();
          _resultados = const [];
        });
      }
      _focoBusqueda.requestFocus();
    },
  };

  @override
  Widget build(BuildContext context) {
    return CallbackShortcuts(
      bindings: _atajos,
      child: Focus(autofocus: true, child: _contenido(context)),
    );
  }

  Widget _contenido(BuildContext context) {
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
                      'Punto de venta',
                      style: Theme.of(context).textTheme.headlineSmall
                          ?.copyWith(fontWeight: FontWeight.w800),
                    ),
                    const Text(
                      'Busca por nombre o escanea un código y confirma el cobro. '
                      'F2 buscar · F4 pago · F6 lector móvil · F9 confirmar.',
                      style: TextStyle(color: textoSuave),
                    ),
                  ],
                ),
              ),
              if (!estado.tieneAutoridad)
                const EtiquetaEstado(
                  texto: 'Solo lectura',
                  color: Color(0xFF9A6A00),
                ),
            ],
          ),
          if (!estado.tieneAutoridad) ...[
            const SizedBox(height: 12),
            const Aviso(
              texto:
                  'Esta PC no tiene la autoridad comercial. Transfiere el '
                  'control desde la pantalla Control para poder vender.',
              esError: true,
            ),
          ],
          if (_pendiente != null) ...[
            const SizedBox(height: 12),
            _AvisoVentaPendiente(
              motivo: _motivoPendiente,
              verificando: _verificando,
              alVerificar: _verificarPendiente,
              alDescartar: _descartarPendiente,
            ),
          ],
          const SizedBox(height: 12),
          _BarraLector(
            lector: _lector,
            conectado: estado.tiempoRealConectado,
            habilitado: _pendiente == null && !_registrando,
            alAlternar: _alternarLector,
          ),
          const SizedBox(height: 16),
          LayoutBuilder(
            builder: (context, restricciones) {
              final ancho = restricciones.maxWidth;
              final izquierda = _PanelCarrito(
                estado: estado,
                busqueda: _busqueda,
                focoBusqueda: _focoBusqueda,
                resultados: _resultados,
                items: _items,
                buscando: _buscando,
                alBuscar: _buscar,
                alAgregar: _agregar,
                alCambiarCantidad: _cambiarCantidad,
                alQuitar: _quitar,
              );
              final derecha = _PanelCobro(
                estado: estado,
                subtotal: _subtotal,
                descuento: _descuento,
                descuentoCentimos: _descuentoCentimos,
                total: _total,
                pagado: _pagado,
                restante: _restante,
                pagos: _pagos,
                confirmarCero: _confirmarCero,
                alCambiarCero: (valor) =>
                    setState(() => _confirmarCero = valor),
                alAgregarPago: _abrirPago,
                alQuitarPago: (pago) => setState(() => _pagos.remove(pago)),
                alConfirmar: _puedeConfirmar ? _confirmar : null,
                registrando: _registrando,
              );
              if (ancho < 980) {
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [izquierda, const SizedBox(height: 16), derecha],
                );
              }
              return Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Expanded(flex: 3, child: izquierda),
                  const SizedBox(width: 16),
                  Expanded(flex: 2, child: derecha),
                ],
              );
            },
          ),
          if (_error != null) ...[
            const SizedBox(height: 14),
            Aviso(texto: _error!, esError: true),
          ],
          if (_mensaje != null) ...[
            const SizedBox(height: 14),
            Aviso(texto: _mensaje!),
          ],
        ],
      ),
    );
  }
}

class _BarraLector extends StatelessWidget {
  const _BarraLector({
    required this.lector,
    required this.conectado,
    required this.habilitado,
    required this.alAlternar,
  });

  final LectorRemoto lector;
  final bool conectado;
  final bool habilitado;
  final VoidCallback alAlternar;

  @override
  Widget build(BuildContext context) {
    final (texto, color) = switch (lector.estado) {
      EstadoLector.inactivo => ('Lector remoto apagado', textoSuave),
      EstadoLector.solicitando => ('Solicitando…', const Color(0xFF9A6A00)),
      EstadoLector.esperandoMovil => (
        'Esperando al móvil',
        const Color(0xFF9A6A00),
      ),
      EstadoLector.activo => ('Lector remoto activo', const Color(0xFF1B7F3B)),
      EstadoLector.pausado => ('En pausa', const Color(0xFF9A6A00)),
      EstadoLector.ocupado => ('Móvil ocupado', const Color(0xFFB3261E)),
    };
    return Row(
      children: [
        Icon(Icons.qr_code_scanner, color: color),
        const SizedBox(width: 8),
        EtiquetaEstado(texto: texto, color: color),
        const SizedBox(width: 10),
        Expanded(
          child: Text(
            !conectado
                ? 'Sin conexión en tiempo real: usa el lector o el teclado de esta PC.'
                : (lector.mensaje ??
                      'Usa el móvil vinculado como lector de códigos.'),
            style: const TextStyle(color: textoSuave, fontSize: 12),
            overflow: TextOverflow.ellipsis,
          ),
        ),
        const SizedBox(width: 10),
        OutlinedButton.icon(
          onPressed: (conectado || lector.abierto) && habilitado
              ? alAlternar
              : null,
          icon: Icon(lector.abierto ? Icons.stop : Icons.phone_android),
          label: Text(
            lector.abierto ? 'Detener lector' : 'Usar móvil como lector',
          ),
        ),
      ],
    );
  }
}

class _AvisoVentaPendiente extends StatelessWidget {
  const _AvisoVentaPendiente({
    required this.motivo,
    required this.verificando,
    required this.alVerificar,
    required this.alDescartar,
  });

  final String? motivo;
  final bool verificando;
  final VoidCallback alVerificar;
  final VoidCallback alDescartar;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: const Color(0xFFFFF6DA),
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: const Color(0xFFE2C766)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Row(
            children: [
              Icon(Icons.help_outline, color: Color(0xFF8A6D00)),
              SizedBox(width: 10),
              Expanded(
                child: Text(
                  'Venta sin verificar',
                  style: TextStyle(
                    fontWeight: FontWeight.w700,
                    color: Color(0xFF5C4800),
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 6),
          Text(
            'No se sabe si el servidor confirmó la última venta'
            '${motivo == null ? '' : ' ($motivo)'}. Verifícala: se reenvía '
            'la misma venta y el servidor no la duplica. No se pueden '
            'registrar ventas nuevas hasta resolverla.',
            style: const TextStyle(color: Color(0xFF5C4800)),
          ),
          const SizedBox(height: 12),
          Wrap(
            spacing: 10,
            runSpacing: 8,
            children: [
              FilledButton.icon(
                onPressed: verificando ? null : alVerificar,
                icon: const Icon(Icons.sync),
                label: Text(verificando ? 'Verificando…' : 'Verificar venta'),
              ),
              TextButton(
                onPressed: verificando ? null : alDescartar,
                child: const Text('Descartar registro local'),
              ),
            ],
          ),
        ],
      ),
    );
  }
}

class _PanelCarrito extends StatelessWidget {
  const _PanelCarrito({
    required this.estado,
    required this.busqueda,
    required this.focoBusqueda,
    required this.resultados,
    required this.items,
    required this.buscando,
    required this.alBuscar,
    required this.alAgregar,
    required this.alCambiarCantidad,
    required this.alQuitar,
  });

  final AppState estado;
  final TextEditingController busqueda;
  final FocusNode focoBusqueda;
  final List<Producto> resultados;
  final List<_CarritoItem> items;
  final bool buscando;
  final Future<void> Function() alBuscar;
  final void Function(Producto) alAgregar;
  final void Function(_CarritoItem, int) alCambiarCantidad;
  final void Function(_CarritoItem) alQuitar;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Tarjeta(
          child: Row(
            children: [
              Expanded(
                child: TextField(
                  controller: busqueda,
                  focusNode: focoBusqueda,
                  autofocus: true,
                  onSubmitted: (_) => alBuscar(),
                  decoration: const InputDecoration(
                    labelText: 'Buscar o escanear código',
                    prefixIcon: Icon(Icons.qr_code_scanner),
                    hintText: 'Ej. bujía, MS-PC-000001, 1234567890',
                  ),
                ),
              ),
              const SizedBox(width: 10),
              FilledButton(
                onPressed: buscando ? null : alBuscar,
                child: buscando
                    ? const SizedBox(
                        width: 18,
                        height: 18,
                        child: CircularProgressIndicator(
                          strokeWidth: 2.4,
                          color: Colors.white,
                        ),
                      )
                    : const Text('Buscar'),
              ),
            ],
          ),
        ),
        if (resultados.isNotEmpty) ...[
          const SizedBox(height: 12),
          Tarjeta(
            titulo: 'Resultados',
            child: SizedBox(
              height: 210,
              child: ListView.separated(
                itemCount: resultados.length,
                separatorBuilder: (_, _) => const Divider(height: 1),
                itemBuilder: (context, indice) {
                  final producto = resultados[indice];
                  return ListTile(
                    dense: true,
                    contentPadding: EdgeInsets.zero,
                    title: Text(
                      producto.nombre,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                    subtitle: Text(
                      '${producto.codigoInterno}'
                      '${producto.marca != null ? ' · ${producto.marca}' : ''}'
                      ' · stock ${producto.stockActual}',
                    ),
                    trailing: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Text(
                          soles(producto.precioVentaCentimos),
                          style: const TextStyle(fontWeight: FontWeight.w700),
                        ),
                        const SizedBox(width: 10),
                        IconButton(
                          tooltip: 'Agregar',
                          onPressed: producto.stockActual > 0
                              ? () => alAgregar(producto)
                              : null,
                          icon: const Icon(Icons.add_circle_outline),
                        ),
                      ],
                    ),
                  );
                },
              ),
            ),
          ),
        ],
        const SizedBox(height: 12),
        Tarjeta(
          titulo: 'Carrito',
          child: items.isEmpty
              ? const MensajeVacio(
                  titulo: 'El carrito está vacío',
                  detalle: 'Busca un producto por nombre o código.',
                  icono: Icons.shopping_cart_outlined,
                )
              : Column(
                  children: [
                    for (final item in items)
                      Padding(
                        padding: const EdgeInsets.symmetric(vertical: 8),
                        child: Row(
                          children: [
                            Expanded(
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Text(
                                    item.producto.nombre,
                                    style: const TextStyle(
                                      fontWeight: FontWeight.w600,
                                    ),
                                  ),
                                  Text(
                                    '${soles(item.producto.precioVentaCentimos)} · stock ${item.producto.stockActual}',
                                    style: const TextStyle(
                                      fontSize: 12,
                                      color: textoSuave,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                            IconButton(
                              onPressed: () => alCambiarCantidad(item, -1),
                              icon: const Icon(Icons.remove_circle_outline),
                              tooltip: 'Quitar una unidad',
                            ),
                            SizedBox(
                              width: 30,
                              child: Text(
                                '${item.cantidad}',
                                textAlign: TextAlign.center,
                                style: const TextStyle(
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                            ),
                            IconButton(
                              onPressed: () => alCambiarCantidad(item, 1),
                              icon: const Icon(Icons.add_circle_outline),
                              tooltip: 'Agregar una unidad',
                            ),
                            SizedBox(
                              width: 92,
                              child: Text(
                                soles(item.subtotal),
                                textAlign: TextAlign.right,
                                style: const TextStyle(
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                            ),
                            IconButton(
                              tooltip: 'Quitar del carrito',
                              onPressed: () => alQuitar(item),
                              icon: const Icon(Icons.delete_outline),
                            ),
                          ],
                        ),
                      ),
                  ],
                ),
        ),
      ],
    );
  }
}

class _PanelCobro extends StatelessWidget {
  const _PanelCobro({
    required this.estado,
    required this.subtotal,
    required this.descuento,
    required this.descuentoCentimos,
    required this.total,
    required this.pagado,
    required this.restante,
    required this.pagos,
    required this.confirmarCero,
    required this.alCambiarCero,
    required this.alAgregarPago,
    required this.alQuitarPago,
    required this.alConfirmar,
    required this.registrando,
  });

  final AppState estado;
  final int subtotal;
  final TextEditingController descuento;
  final int descuentoCentimos;
  final int total;
  final int pagado;
  final int restante;
  final List<_PagoBorrador> pagos;
  final bool confirmarCero;
  final ValueChanged<bool> alCambiarCero;
  final Future<void> Function() alAgregarPago;
  final void Function(_PagoBorrador) alQuitarPago;
  final Future<void> Function()? alConfirmar;
  final bool registrando;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Tarjeta(
          titulo: 'Resumen',
          child: Column(
            children: [
              _fila('Subtotal', soles(subtotal)),
              const SizedBox(height: 10),
              TextField(
                controller: descuento,
                decoration: const InputDecoration(
                  labelText: 'Descuento fijo (S/)',
                  prefixIcon: Icon(Icons.local_offer_outlined),
                ),
                keyboardType: const TextInputType.numberWithOptions(
                  decimal: true,
                ),
              ),
              if (descuentoCentimos > subtotal)
                const Padding(
                  padding: EdgeInsets.only(top: 8),
                  child: Aviso(
                    texto: 'El descuento no puede superar el subtotal.',
                    esError: true,
                  ),
                ),
              const Divider(height: 24),
              _fila('Total', soles(total), fuerte: true),
              const SizedBox(height: 8),
              _fila('Pagado', soles(pagado)),
              _fila(
                'Restante',
                soles(restante < 0 ? 0 : restante),
                color: restante == 0 ? verdeMotoStock : const Color(0xFF9A6A00),
              ),
            ],
          ),
        ),
        const SizedBox(height: 12),
        Tarjeta(
          titulo: 'Pagos',
          acciones: [
            TextButton.icon(
              onPressed: restante > 0 ? alAgregarPago : null,
              icon: const Icon(Icons.add),
              label: const Text('Agregar'),
            ),
          ],
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (pagos.isEmpty)
                const Text(
                  'Agrega al menos un medio de pago para cubrir el total.',
                  style: TextStyle(color: textoSuave, fontSize: 13),
                ),
              for (final pago in pagos)
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 5),
                  child: Row(
                    children: [
                      Expanded(
                        child: Text(
                          pago.metodo,
                          style: const TextStyle(fontWeight: FontWeight.w600),
                        ),
                      ),
                      Text(
                        soles(pago.importeCentimos),
                        style: const TextStyle(fontWeight: FontWeight.w600),
                      ),
                      if (pago.vuelto != null && pago.vuelto! > 0)
                        Padding(
                          padding: const EdgeInsets.only(left: 8),
                          child: Text(
                            'vuelto ${soles(pago.vuelto!)}',
                            style: const TextStyle(
                              fontSize: 11,
                              color: textoSuave,
                            ),
                          ),
                        ),
                      IconButton(
                        tooltip: 'Quitar pago',
                        onPressed: () => alQuitarPago(pago),
                        icon: const Icon(Icons.close, size: 18),
                      ),
                    ],
                  ),
                ),
              if (total == 0 && subtotal > 0) ...[
                const SizedBox(height: 10),
                CheckboxListTile(
                  contentPadding: EdgeInsets.zero,
                  value: confirmarCero,
                  onChanged: (valor) => alCambiarCero(valor ?? false),
                  title: const Text('Confirmar venta a total cero'),
                  subtitle: const Text(
                    'El descuento cubre todo el importe.',
                    style: TextStyle(fontSize: 11),
                  ),
                ),
              ],
            ],
          ),
        ),
        const SizedBox(height: 12),
        FilledButton.icon(
          onPressed: alConfirmar,
          icon: registrando
              ? const SizedBox(
                  width: 18,
                  height: 18,
                  child: CircularProgressIndicator(
                    strokeWidth: 2.4,
                    color: Colors.white,
                  ),
                )
              : const Icon(Icons.check_circle_outline),
          label: Text(
            registrando ? 'Registrando…' : 'Confirmar venta · ${soles(total)}',
          ),
        ),
        const SizedBox(height: 8),
        if (!estado.tieneAutoridad)
          const Text(
            'Sin autoridad comercial en esta PC.',
            textAlign: TextAlign.center,
            style: TextStyle(fontSize: 12, color: Color(0xFF9A6A00)),
          )
        else if (total > 0 && restante != 0)
          Text(
            restante > 0
                ? 'Faltan ${soles(restante)} por cubrir.'
                : 'Los pagos exceden el total en ${soles(-restante)}.',
            textAlign: TextAlign.center,
            style: const TextStyle(fontSize: 12, color: Color(0xFF9A6A00)),
          ),
      ],
    );
  }

  Widget _fila(
    String etiqueta,
    String valor, {
    bool fuerte = false,
    Color? color,
  }) {
    return Row(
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
            fontSize: fuerte ? 20 : 14,
            color: color,
          ),
        ),
      ],
    );
  }
}

class _DialogoPago extends StatefulWidget {
  const _DialogoPago({required this.restante, required this.alAgregar});

  final int restante;
  final void Function(String metodo, int importe, int? recibido) alAgregar;

  @override
  State<_DialogoPago> createState() => _DialogoPagoState();
}

class _DialogoPagoState extends State<_DialogoPago> {
  String _metodo = 'EFECTIVO';
  late final TextEditingController _importe = TextEditingController(
    text: solesEditable(widget.restante),
  );
  late final TextEditingController _recibido = TextEditingController(
    text: solesEditable(widget.restante),
  );
  String? _error;

  @override
  void dispose() {
    _importe.dispose();
    _recibido.dispose();
    super.dispose();
  }

  void _agregar() {
    final importe = centimosDesdeTexto(_importe.text);
    if (importe == null || importe <= 0) {
      setState(() => _error = 'Escribe un importe válido.');
      return;
    }
    if (importe > widget.restante) {
      setState(() => _error = 'El importe supera lo que falta cobrar.');
      return;
    }
    int? recibido;
    if (_metodo == 'EFECTIVO') {
      recibido = centimosDesdeTexto(_recibido.text);
      if (recibido == null || recibido < importe) {
        setState(() => _error = 'El efectivo recibido debe cubrir el importe.');
        return;
      }
    }
    widget.alAgregar(_metodo, importe, recibido);
    Navigator.of(context).pop();
  }

  @override
  Widget build(BuildContext context) {
    final importe = centimosDesdeTexto(_importe.text) ?? 0;
    final recibido = centimosDesdeTexto(_recibido.text) ?? 0;
    final vuelto = _metodo == 'EFECTIVO' && recibido > importe
        ? recibido - importe
        : 0;
    return AlertDialog(
      title: const Text('Agregar pago'),
      content: SizedBox(
        width: 380,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text('Falta cobrar ${soles(widget.restante)}'),
            const SizedBox(height: 14),
            DropdownButtonFormField<String>(
              initialValue: _metodo,
              decoration: const InputDecoration(labelText: 'Medio de pago'),
              items: const [
                DropdownMenuItem(value: 'EFECTIVO', child: Text('Efectivo')),
                DropdownMenuItem(value: 'YAPE', child: Text('Yape')),
                DropdownMenuItem(value: 'PLIN', child: Text('Plin')),
              ],
              onChanged: (valor) {
                if (valor != null) setState(() => _metodo = valor);
              },
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _importe,
              keyboardType: const TextInputType.numberWithOptions(
                decimal: true,
              ),
              decoration: const InputDecoration(
                labelText: 'Importe (S/)',
                prefixIcon: Icon(Icons.payments_outlined),
              ),
              onChanged: (_) => setState(() {}),
            ),
            if (_metodo == 'EFECTIVO') ...[
              const SizedBox(height: 12),
              TextField(
                controller: _recibido,
                keyboardType: const TextInputType.numberWithOptions(
                  decimal: true,
                ),
                decoration: const InputDecoration(
                  labelText: 'Efectivo recibido (S/)',
                  prefixIcon: Icon(Icons.account_balance_wallet_outlined),
                ),
                onChanged: (_) => setState(() {}),
              ),
              if (vuelto > 0)
                Padding(
                  padding: const EdgeInsets.only(top: 8),
                  child: Text(
                    'Vuelto: ${soles(vuelto)}',
                    style: const TextStyle(
                      fontWeight: FontWeight.w700,
                      color: verdeMotoStock,
                    ),
                  ),
                ),
            ],
            if (_error != null)
              Padding(
                padding: const EdgeInsets.only(top: 12),
                child: Aviso(texto: _error!, esError: true),
              ),
          ],
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: const Text('Cancelar'),
        ),
        FilledButton(onPressed: _agregar, child: const Text('Agregar')),
      ],
    );
  }
}
