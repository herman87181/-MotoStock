import 'dart:convert';

import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../api/models.dart';
import '../state/app_state.dart';
import '../theme.dart';
import '../widgets/comunes.dart';

const _entidades = <String, String>{
  '': 'Todas',
  'venta': 'Ventas',
  'devolucion': 'Devoluciones',
  'producto': 'Productos',
  'codigo': 'Códigos',
  'operacion_inventario': 'Movimientos',
  'conteo': 'Conteos',
  'control': 'Control',
  'dispositivo': 'Dispositivos',
  'sesion': 'Sesiones',
  'usuario': 'Usuario',
  'operacion_sincronizacion': 'Sincronización',
};

/// Actividad: auditoría de solo lectura (docs/09). Nada se edita desde aquí.
class PantallaActividad extends StatefulWidget {
  const PantallaActividad({super.key, required this.state});

  final AppState state;

  @override
  State<PantallaActividad> createState() => _PantallaActividadState();
}

class _PantallaActividadState extends State<PantallaActividad> {
  final _accion = TextEditingController();
  final List<EventoAuditoria> _eventos = [];
  String _entidad = '';
  String? _cursor;
  bool _cargando = false;
  bool _iniciado = false;
  String? _error;
  EventoAuditoria? _seleccionado;

  @override
  void dispose() {
    _accion.dispose();
    super.dispose();
  }

  Future<void> _cargar({bool mas = false}) async {
    setState(() {
      _cargando = true;
      _error = null;
      _iniciado = true;
    });
    try {
      final accion = _accion.text.trim().toUpperCase();
      final pagina = await widget.state.servicio.auditoria(
        accion: accion.isEmpty ? null : accion,
        entidad: _entidad.isEmpty ? null : _entidad,
        cursor: mas ? _cursor : null,
      );
      if (!mounted) return;
      setState(() {
        if (!mas) {
          _eventos.clear();
          _seleccionado = null;
        }
        _eventos.addAll(pagina.items);
        _cursor = pagina.siguienteCursor;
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
    if (!_iniciado && !_cargando) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted && !_iniciado) _cargar();
      });
    }
    final formato = DateFormat('dd/MM/yyyy HH:mm:ss');
    return Padding(
      padding: const EdgeInsets.all(20),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            'Actividad',
            style: Theme.of(context).textTheme.headlineSmall
                ?.copyWith(fontWeight: FontWeight.w800),
          ),
          const Text(
            'Registro de auditoría: quién hizo qué, desde qué dispositivo y '
            'cuándo. Solo lectura.',
            style: TextStyle(color: textoSuave),
          ),
          const SizedBox(height: 14),
          Wrap(
            spacing: 12,
            runSpacing: 10,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              DropdownButton<String>(
                value: _entidad,
                items: [
                  for (final entrada in _entidades.entries)
                    DropdownMenuItem(
                      value: entrada.key,
                      child: Text(entrada.value),
                    ),
                ],
                onChanged: (valor) {
                  setState(() => _entidad = valor ?? '');
                  _cargar();
                },
              ),
              SizedBox(
                width: 260,
                child: TextField(
                  controller: _accion,
                  decoration: const InputDecoration(
                    hintText: 'Acción (p. ej. REGISTRAR_VENTA)',
                    prefixIcon: Icon(Icons.filter_alt_outlined),
                  ),
                  onSubmitted: (_) => _cargar(),
                ),
              ),
              IconButton(
                tooltip: 'Actualizar',
                onPressed: _cargando ? null : _cargar,
                icon: const Icon(Icons.refresh),
              ),
            ],
          ),
          if (_error != null) ...[
            const SizedBox(height: 10),
            Aviso(texto: _error!, esError: true),
          ],
          const SizedBox(height: 10),
          Expanded(
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(
                  flex: 3,
                  child: _eventos.isEmpty && !_cargando
                      ? const MensajeVacio(
                          titulo: 'Sin eventos',
                          detalle: 'No hay actividad con estos filtros.',
                          icono: Icons.history,
                        )
                      : ListView.builder(
                          itemCount: _eventos.length + 1,
                          itemBuilder: (context, indice) {
                            if (indice == _eventos.length) {
                              if (_cargando) {
                                return const Padding(
                                  padding: EdgeInsets.all(12),
                                  child: Center(
                                    child: CircularProgressIndicator(),
                                  ),
                                );
                              }
                              return _cursor == null
                                  ? const SizedBox.shrink()
                                  : TextButton(
                                      onPressed: () => _cargar(mas: true),
                                      child: const Text('Cargar más'),
                                    );
                            }
                            final evento = _eventos[indice];
                            return ListTile(
                              dense: true,
                              selected: evento.id == _seleccionado?.id,
                              title: Text(evento.accion),
                              subtitle: Text(
                                '${_entidades[evento.entidad] ?? evento.entidad}'
                                ' · ${evento.actorTipo}'
                                '${evento.motivo != null ? ' · ${evento.motivo}' : ''}',
                              ),
                              trailing: Text(
                                formato.format(evento.fechaServidor.toLocal()),
                                style: const TextStyle(fontSize: 12),
                              ),
                              onTap: () =>
                                  setState(() => _seleccionado = evento),
                            );
                          },
                        ),
                ),
                const SizedBox(width: 14),
                Expanded(flex: 2, child: _Detalle(evento: _seleccionado)),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _Detalle extends StatelessWidget {
  const _Detalle({required this.evento});

  final EventoAuditoria? evento;

  String _json(Map<String, dynamic>? valor) =>
      valor == null ? '—' : const JsonEncoder.withIndent('  ').convert(valor);

  @override
  Widget build(BuildContext context) {
    final actual = evento;
    if (actual == null) {
      return const Tarjeta(
        titulo: 'Detalle',
        child: Text(
          'Selecciona un evento.',
          style: TextStyle(color: textoSuave),
        ),
      );
    }
    return Tarjeta(
      titulo: actual.accion,
      child: SingleChildScrollView(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Dato(etiqueta: 'Entidad', valor: actual.entidad),
            Dato(etiqueta: 'ID', valor: actual.entidadId ?? '—'),
            Dato(etiqueta: 'Dispositivo', valor: actual.dispositivoId ?? '—'),
            Dato(etiqueta: 'Motivo', valor: actual.motivo ?? '—'),
            const SizedBox(height: 10),
            const Text('Antes', style: TextStyle(fontWeight: FontWeight.w600)),
            SelectableText(
              _json(actual.valorAnterior),
              style: const TextStyle(fontFamily: 'monospace', fontSize: 12),
            ),
            const SizedBox(height: 10),
            const Text(
              'Después',
              style: TextStyle(fontWeight: FontWeight.w600),
            ),
            SelectableText(
              _json(actual.valorNuevo),
              style: const TextStyle(fontFamily: 'monospace', fontSize: 12),
            ),
          ],
        ),
      ),
    );
  }
}
