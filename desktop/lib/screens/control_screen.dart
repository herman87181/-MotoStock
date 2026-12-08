import 'package:flutter/services.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';
import 'package:qr_flutter/qr_flutter.dart';

import '../api/api_client.dart';
import '../api/models.dart';
import '../state/app_state.dart';
import '../theme.dart';
import '../widgets/comunes.dart';

/// Dispositivos, vínculo con el móvil y transferencia de la autoridad comercial.
class PantallaControl extends StatefulWidget {
  const PantallaControl({super.key, required this.state});

  final AppState state;

  @override
  State<PantallaControl> createState() => _PantallaControlState();
}

class _PantallaControlState extends State<PantallaControl> {
  List<DispositivoItem> _dispositivos = const [];
  Vinculacion? _vinculacion;
  TokenVinculacion? _token;
  bool _cargando = true;
  bool _ocupado = false;
  String? _error;

  AppState get estado => widget.state;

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
      final servicio = estado.servicio;
      final dispositivos = await servicio.dispositivos();
      final vinculacion = await servicio.vinculacionActual();
      await estado.refrescarControl();
      if (!mounted) return;
      setState(() {
        _dispositivos = dispositivos;
        _vinculacion = vinculacion;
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

  /// Ejecuta una acción de control y aplica el estado devuelto por el servidor.
  /// No se muestra éxito hasta que el servidor persiste el nuevo estado.
  Future<void> _ejecutar(
    Future<ControlInfo> Function() accion,
    String exito,
  ) async {
    setState(() => _ocupado = true);
    try {
      final control = await accion();
      estado.aplicarControlExterno(control);
      if (mounted) mostrarSnack(context, exito);
    } catch (error) {
      if (mounted) mostrarSnack(context, mensajeDeError(error), error: true);
      await estado.refrescarControl();
    } finally {
      if (mounted) setState(() => _ocupado = false);
    }
  }

  Future<void> _transferirA(DispositivoItem destino) async {
    final control = estado.sesion?.control;
    if (control == null) return;
    final ok = await confirmar(
      context,
      titulo: 'Transferir autoridad a ${destino.nombre}',
      mensaje:
          'Esta PC dejará de poder vender en cuanto se inicie la '
          'transferencia. El móvil obtendrá la autoridad cuando aplique los '
          'cambios pendientes y la active.',
      accion: 'Iniciar transferencia',
    );
    if (!ok) return;
    await _ejecutar(
      () => estado.servicio.solicitarControl(
        transferenciaId: nuevoUuid(),
        destinoId: destino.id,
        versionEsperada: control.versionControl,
      ),
      'Transferencia iniciada. Esperando al móvil.',
    );
  }

  Future<void> _solicitarParaEstaPc() async {
    final sesion = estado.sesion;
    if (sesion == null) return;
    await _ejecutar(
      () => estado.servicio.solicitarControl(
        transferenciaId: nuevoUuid(),
        destinoId: sesion.dispositivo.id,
        versionEsperada: sesion.control.versionControl,
      ),
      'Solicitud enviada. El móvil debe sincronizar y liberar la autoridad.',
    );
  }

  Future<void> _activarEnEstaPc() async {
    final control = estado.sesion?.control;
    final transferencia = control?.transferencia;
    if (control == null || transferencia == null) return;
    await _ejecutar(
      () => estado.servicio.activarControl(
        transferenciaId: transferencia.transferenciaId,
        versionControl: control.versionControl,
        cursorAplicado: control.ultimoCursor,
      ),
      'Esta PC tiene ahora la autoridad comercial.',
    );
  }

  Future<void> _cancelarTransferencia() async {
    final control = estado.sesion?.control;
    final transferencia = control?.transferencia;
    if (control == null || transferencia == null) return;
    final ok = await confirmar(
      context,
      titulo: 'Cancelar la transferencia',
      mensaje:
          'El móvil todavía no activó la autoridad. Si cancelas, esta PC la '
          'recupera y una activación tardía del móvil será rechazada.',
      accion: 'Cancelar transferencia',
    );
    if (!ok) return;
    await _ejecutar(
      () => estado.servicio.cancelarControl(
        transferenciaId: transferencia.transferenciaId,
        versionControl: control.versionControl,
        motivo: 'Cancelada desde la PC: el móvil no activó la autoridad',
      ),
      'Transferencia cancelada. Esta PC conserva la autoridad.',
    );
  }

  Future<void> _tomarAutoridadInicial() async {
    final control = estado.sesion?.control;
    if (control == null) return;
    await _ejecutar(
      () => estado.servicio.activarControlInicial(
        versionControl: control.versionControl,
        cursorAplicado: control.ultimoCursor,
      ),
      'Esta PC tiene ahora la autoridad comercial.',
    );
  }

  Future<void> _generarToken() async {
    setState(() => _ocupado = true);
    try {
      final token = await estado.servicio.crearTokenVinculacion();
      if (mounted) setState(() => _token = token);
    } catch (error) {
      if (mounted) mostrarSnack(context, mensajeDeError(error), error: true);
    } finally {
      if (mounted) setState(() => _ocupado = false);
    }
  }

  Future<void> _revocarVinculo() async {
    final activa = _vinculacion;
    if (activa == null) return;
    final motivo = await _pedirMotivoRevocacion();
    if (motivo == null || !mounted) return;
    setState(() => _ocupado = true);
    try {
      await estado.servicio.revocarVinculacion(activa.id, motivo);
      final vinculacion = await estado.servicio.vinculacionActual();
      if (mounted) {
        setState(() {
          _vinculacion = vinculacion;
          _token = null;
        });
        mostrarSnack(
          context,
          'Vínculo revocado. El móvil ya no recibirá lecturas.',
        );
      }
    } catch (error) {
      if (mounted) mostrarSnack(context, mensajeDeError(error), error: true);
    } finally {
      if (mounted) setState(() => _ocupado = false);
    }
  }

  Future<String?> _pedirMotivoRevocacion() async {
    final controlador = TextEditingController(text: 'Revocado desde la PC');
    final resultado = await showDialog<String>(
      context: context,
      builder: (contexto) => AlertDialog(
        title: const Text('Revocar vínculo con el móvil'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text(
              'El lector remoto dejará de funcionar de inmediato. Podrás '
              'vincular otro móvil con un código nuevo.',
            ),
            const SizedBox(height: 12),
            TextField(
              controller: controlador,
              autofocus: true,
              maxLength: 200,
              decoration: const InputDecoration(labelText: 'Motivo'),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(contexto),
            child: const Text('Cancelar'),
          ),
          FilledButton(
            onPressed: () {
              final texto = controlador.text.trim();
              Navigator.pop(
                contexto,
                texto.isEmpty ? 'Revocado desde la PC' : texto,
              );
            },
            child: const Text('Revocar'),
          ),
        ],
      ),
    );
    controlador.dispose();
    return resultado;
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: estado,
      builder: (context, _) => SingleChildScrollView(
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
                        'Dispositivos y control',
                        style: Theme.of(context).textTheme.headlineSmall
                            ?.copyWith(fontWeight: FontWeight.w800),
                      ),
                      const Text(
                        'Solo un dispositivo puede vender a la vez. Aquí ves '
                        'quién tiene la autoridad y puedes transferirla.',
                        style: TextStyle(color: textoSuave),
                      ),
                    ],
                  ),
                ),
                IconButton(
                  tooltip: 'Actualizar',
                  onPressed: _ocupado ? null : _cargar,
                  icon: const Icon(Icons.refresh),
                ),
              ],
            ),
            const SizedBox(height: 16),
            if (_cargando)
              const Cargando(mensaje: 'Consultando el control…')
            else if (_error != null)
              MensajeVacio(
                titulo: 'No se pudo consultar el control',
                detalle: _error,
                icono: Icons.cloud_off,
                accion: FilledButton.icon(
                  onPressed: _cargar,
                  icon: const Icon(Icons.refresh),
                  label: const Text('Reintentar'),
                ),
              )
            else ...[
              _TarjetaAutoridad(
                estado: estado,
                dispositivos: _dispositivos,
                ocupado: _ocupado,
                alSolicitar: _solicitarParaEstaPc,
                alActivar: _activarEnEstaPc,
                alCancelar: _cancelarTransferencia,
                alTomarInicial: _tomarAutoridadInicial,
              ),
              const SizedBox(height: 14),
              _TarjetaDispositivos(
                estado: estado,
                dispositivos: _dispositivos,
                ocupado: _ocupado,
                alTransferir: _transferirA,
              ),
              const SizedBox(height: 14),
              _TarjetaVinculo(
                vinculacion: _vinculacion,
                token: _token,
                dispositivos: _dispositivos,
                ocupado: _ocupado,
                alGenerar: _generarToken,
                alRevocar: _revocarVinculo,
              ),
            ],
          ],
        ),
      ),
    );
  }
}

String _nombreDispositivo(List<DispositivoItem> dispositivos, String? id) {
  if (id == null) return 'ninguno';
  for (final dispositivo in dispositivos) {
    if (dispositivo.id == id) return dispositivo.nombre;
  }
  return 'dispositivo desconocido';
}

String etiquetaEtapa(String? etapa) {
  switch (etapa) {
    case 'PREPARANDO_DESTINO':
      return 'El móvil destino debe sincronizar y activar la autoridad.';
    case 'DRENANDO_MOVIL':
      return 'El móvil debe enviar sus operaciones pendientes y liberar la '
          'autoridad.';
    case 'ORIGEN_LIBERADO':
      return 'El origen liberó la autoridad. El destino ya puede activarla.';
    case 'COMPLETADA':
      return 'Transferencia completada.';
    case 'CANCELADA':
      return 'La transferencia se canceló; la autoridad volvió al origen.';
    default:
      return 'Estado de transferencia: ${etapa ?? 'desconocido'}.';
  }
}

class _TarjetaAutoridad extends StatelessWidget {
  const _TarjetaAutoridad({
    required this.estado,
    required this.dispositivos,
    required this.ocupado,
    required this.alSolicitar,
    required this.alActivar,
    required this.alCancelar,
    required this.alTomarInicial,
  });

  final AppState estado;
  final List<DispositivoItem> dispositivos;
  final bool ocupado;
  final VoidCallback alSolicitar;
  final VoidCallback alActivar;
  final VoidCallback alCancelar;
  final VoidCallback alTomarInicial;

  @override
  Widget build(BuildContext context) {
    final sesion = estado.sesion;
    if (sesion == null) return const SizedBox.shrink();
    final control = sesion.control;
    final transferencia = control.transferencia;
    final propio = sesion.dispositivo.id;
    final enTransferencia = control.estado == 'TRANSFERRING';
    final soyDestino = enTransferencia && transferencia?.destinoId == propio;
    final puedeActivar =
        soyDestino && transferencia?.etapa == 'ORIGEN_LIBERADO';
    final movilTieneAutoridad = control.estado == 'MOBILE_ACTIVE';
    final puedeCancelar =
        enTransferencia &&
        transferencia?.origenId == propio &&
        transferencia?.etapa == 'PREPARANDO_DESTINO';
    final sinAsignar = control.estado == 'UNASSIGNED';

    return Tarjeta(
      titulo: 'Autoridad comercial',
      acciones: [
        EtiquetaEstado(
          texto: etiquetaControl(control.estado),
          color: estado.tieneAutoridad
              ? verdeMotoStock
              : const Color(0xFF9A6A00),
        ),
      ],
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Wrap(
            spacing: 28,
            runSpacing: 12,
            children: [
              Dato(
                etiqueta: 'Dispositivo autorizado',
                valor: control.dispositivoAutorizadoId == propio
                    ? 'Esta PC'
                    : _nombreDispositivo(
                        dispositivos,
                        control.dispositivoAutorizadoId,
                      ),
              ),
              Dato(
                etiqueta: 'Versión de control',
                valor: '${control.versionControl}',
              ),
            ],
          ),
          const SizedBox(height: 14),
          if (estado.tieneAutoridad)
            const Aviso(
              texto:
                  'Esta PC puede vender y registrar movimientos mientras tenga '
                  'conexión. Sin conexión no confirma ventas.',
            )
          else if (enTransferencia && transferencia != null)
            Aviso(texto: etiquetaEtapa(transferencia.etapa))
          else if (movilTieneAutoridad)
            const Aviso(
              texto:
                  'El móvil tiene la autoridad. Esta PC no puede vender hasta '
                  'que el móvil la libere.',
            )
          else
            const Aviso(
              texto: 'No hay un dispositivo con autoridad comercial asignada.',
            ),
          if (movilTieneAutoridad ||
              puedeActivar ||
              puedeCancelar ||
              sinAsignar) ...[
            const SizedBox(height: 14),
            Wrap(
              spacing: 10,
              children: [
                if (movilTieneAutoridad)
                  FilledButton.icon(
                    onPressed: ocupado ? null : alSolicitar,
                    icon: const Icon(Icons.swap_horiz),
                    label: const Text('Solicitar autoridad para esta PC'),
                  ),
                if (puedeActivar)
                  FilledButton.icon(
                    onPressed: ocupado ? null : alActivar,
                    icon: const Icon(Icons.verified_user_outlined),
                    label: const Text('Activar autoridad en esta PC'),
                  ),
                if (puedeCancelar)
                  OutlinedButton.icon(
                    onPressed: ocupado ? null : alCancelar,
                    icon: const Icon(Icons.undo),
                    label: const Text('Cancelar transferencia'),
                  ),
                if (sinAsignar)
                  FilledButton.icon(
                    onPressed: ocupado ? null : alTomarInicial,
                    icon: const Icon(Icons.verified_user_outlined),
                    label: const Text('Tomar la autoridad en esta PC'),
                  ),
              ],
            ),
          ],
        ],
      ),
    );
  }
}

class _TarjetaDispositivos extends StatelessWidget {
  const _TarjetaDispositivos({
    required this.estado,
    required this.dispositivos,
    required this.ocupado,
    required this.alTransferir,
  });

  final AppState estado;
  final List<DispositivoItem> dispositivos;
  final bool ocupado;
  final void Function(DispositivoItem) alTransferir;

  @override
  Widget build(BuildContext context) {
    final propio = estado.sesion?.dispositivo.id;
    final autorizado = estado.sesion?.control.dispositivoAutorizadoId;
    return Tarjeta(
      titulo: 'Dispositivos registrados',
      child: dispositivos.isEmpty
          ? const MensajeVacio(titulo: 'Sin dispositivos registrados')
          : Column(
              children: [
                for (final dispositivo in dispositivos)
                  ListTile(
                    contentPadding: EdgeInsets.zero,
                    leading: Icon(
                      dispositivo.tipo == 'MOBILE'
                          ? Icons.smartphone
                          : Icons.desktop_windows_outlined,
                    ),
                    title: Text(
                      dispositivo.id == propio
                          ? '${dispositivo.nombre} (esta PC)'
                          : dispositivo.nombre,
                    ),
                    subtitle: Text(
                      [
                        dispositivo.tipo == 'MOBILE' ? 'Móvil' : 'PC',
                        dispositivo.activo
                            ? dispositivo.estadoConexion
                            : 'Revocado',
                        if (dispositivo.id == autorizado) 'Con autoridad',
                      ].join(' · '),
                    ),
                    trailing:
                        estado.tieneAutoridad &&
                            dispositivo.tipo == 'MOBILE' &&
                            dispositivo.activo
                        ? OutlinedButton(
                            onPressed: ocupado
                                ? null
                                : () => alTransferir(dispositivo),
                            child: const Text('Transferir autoridad'),
                          )
                        : null,
                  ),
              ],
            ),
    );
  }
}

class _TarjetaVinculo extends StatelessWidget {
  const _TarjetaVinculo({
    required this.vinculacion,
    required this.token,
    required this.dispositivos,
    required this.ocupado,
    required this.alGenerar,
    required this.alRevocar,
  });

  final Vinculacion? vinculacion;
  final TokenVinculacion? token;
  final List<DispositivoItem> dispositivos;
  final bool ocupado;
  final VoidCallback alGenerar;
  final VoidCallback alRevocar;

  @override
  Widget build(BuildContext context) {
    final formato = DateFormat('dd/MM/yyyy HH:mm');
    final activa = vinculacion != null && vinculacion!.revocadoEn == null;
    final codigo = token;
    return Tarjeta(
      titulo: 'Vínculo con el móvil',
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            activa
                ? 'Vinculada con ${_nombreDispositivo(dispositivos, vinculacion!.movilId)} '
                      'desde ${formato.format(vinculacion!.fecha.toLocal())}.'
                : 'Esta PC no está vinculada con ningún móvil.',
          ),
          const SizedBox(height: 12),
          if (codigo != null) ...[
            const Text(
              'Escanea este código QR desde el móvil («Más → Vincular con PC») '
              'o escribe el código a mano. Es de un solo uso y vence pronto.',
              style: TextStyle(color: textoSuave),
            ),
            const SizedBox(height: 12),
            Center(
              child: Container(
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(
                  color: Colors.white,
                  borderRadius: BorderRadius.circular(12),
                ),
                child: QrImageView(
                  data: codigo.token,
                  version: QrVersions.auto,
                  size: 200,
                  backgroundColor: Colors.white,
                  eyeStyle: const QrEyeStyle(
                    eyeShape: QrEyeShape.square,
                    color: Colors.black,
                  ),
                  dataModuleStyle: const QrDataModuleStyle(
                    dataModuleShape: QrDataModuleShape.square,
                    color: Colors.black,
                  ),
                ),
              ),
            ),
            const SizedBox(height: 12),
            Row(
              children: [
                Expanded(
                  child: SelectableText(
                    codigo.token,
                    style: const TextStyle(
                      fontFamily: 'monospace',
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ),
                IconButton(
                  tooltip: 'Copiar código',
                  onPressed: () {
                    Clipboard.setData(ClipboardData(text: codigo.token));
                    mostrarSnack(context, 'Código copiado.');
                  },
                  icon: const Icon(Icons.copy),
                ),
              ],
            ),
            Text(
              'Expira: ${formato.format(codigo.expiracion.toLocal())}',
              style: const TextStyle(fontSize: 12, color: textoSuave),
            ),
            const SizedBox(height: 12),
          ],
          Row(
            children: [
              OutlinedButton.icon(
                onPressed: ocupado ? null : alGenerar,
                icon: const Icon(Icons.link),
                label: Text(codigo == null ? 'Generar código' : 'Generar otro'),
              ),
              if (activa) ...[
                const SizedBox(width: 12),
                TextButton.icon(
                  onPressed: ocupado ? null : alRevocar,
                  icon: const Icon(Icons.link_off),
                  label: const Text('Revocar vínculo'),
                  style: TextButton.styleFrom(
                    foregroundColor: Theme.of(context).colorScheme.error,
                  ),
                ),
              ],
            ],
          ),
        ],
      ),
    );
  }
}
