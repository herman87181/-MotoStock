import 'package:flutter/foundation.dart';

import '../api/api_client.dart';
import '../api/api_exception.dart';
import '../api/models.dart';
import '../api/servicio.dart';
import '../api/tiempo_real.dart';
import 'almacen.dart';
import 'diario_ventas.dart';

/// Estado global de la aplicación: sesión, control y configuración.
class AppState extends ChangeNotifier {
  AppState({
    this._baseUrl = 'http://127.0.0.1:8000/api/v1',
    Almacen? almacen,
    Almacen? diarioAlmacen,
    ApiClient? api,
  }) : _almacen = almacen ?? Almacen() {
    this.api = api ?? ApiClient(baseUrl: _baseUrl);
    this.api.onSesionRenovada = _sesionRenovada;
    this.api.onSesionExpirada = _sesionExpirada;
    servicio = Servicio(
      this.api,
      almacenInciertas: Almacen(nombreArchivo: 'operaciones_inciertas.json'),
    );
    diarioVentas = DiarioVentas(
      almacen: diarioAlmacen ?? Almacen(nombreArchivo: 'venta_pendiente.json'),
      enviar: servicio.enviarVenta,
    );
    tiempoReal = TiempoReal(
      baseUrl: () => _baseUrl,
      token: () => this.api.accessToken,
      renovarToken: this.api.renovarSesion,
    )..alTerminarSesion = _sesionCerradaEnServidor;
    tiempoReal.eventos.listen(_alEventoTiempoReal);
    tiempoReal.cambiosConexion.listen((_) => notifyListeners());
  }

  /// Canal WebSocket (docs/06). Solo avisa: los datos se releen por REST.
  late final TiempoReal tiempoReal;

  /// Aumenta cuando el servidor avisa cambios de productos, stock o ventas, para
  /// que las pantallas abiertas recarguen.
  int versionDatos = 0;

  bool get tiempoRealConectado => tiempoReal.conectado;

  void _alEventoTiempoReal(EventoTiempoReal evento) {
    switch (evento.evento) {
      case 'control.changed' || 'control.transfer_requested':
        refrescarControl();
      case 'products.updated' || 'inventory.updated' || 'sales.created':
        versionDatos += 1;
        notifyListeners();
      case 'session.revoked':
        _sesionCerradaEnServidor();
    }
  }

  void _iniciarTiempoReal() {
    if (_sesion == null || debeCambiarPassword) return;
    tiempoReal.iniciar();
  }

  void _sesionCerradaEnServidor() {
    if (_sesion == null) return;
    tiempoReal.detener();
    _sesion = null;
    _configuracion = null;
    api.limpiar();
    _almacen.borrar();
    _error = 'La sesión se cerró en el servidor. Vuelve a iniciar sesión.';
    notifyListeners();
  }

  late final ApiClient api;
  late final Servicio servicio;
  late final DiarioVentas diarioVentas;
  final Almacen _almacen;

  String _baseUrl;
  Sesion? _sesion;
  Configuracion? _configuracion;
  bool _cargando = false;
  bool _iniciando = true;
  String? _aviso;
  String? _error;
  String? _dispositivoId;

  String get baseUrl => _baseUrl;
  Sesion? get sesion => _sesion;
  Configuracion? get configuracion => _configuracion;
  bool get cargando => _cargando;
  bool get iniciando => _iniciando;
  String? get aviso => _aviso;
  String? get error => _error;
  String? get dispositivoId => _dispositivoId;
  bool get autenticado => _sesion != null;

  bool get tieneAutoridad {
    final actual = _sesion;
    if (actual == null) return false;
    final control = actual.control;
    return control.dispositivoAutorizadoId == actual.dispositivo.id &&
        control.estado == 'DESKTOP_ACTIVE';
  }

  String get estadoControl {
    final actual = _sesion;
    if (actual == null) return 'SIN_SESION';
    return actual.control.estado;
  }

  void cambiarBaseUrl(String valor) {
    final limpio = valor.trim().replaceAll(RegExp(r'/$'), '');
    if (limpio.isEmpty) return;
    _baseUrl = limpio;
    api.baseUrl = limpio;
  }

  void limpiarMensajes() {
    _aviso = null;
    _error = null;
  }

  void mostrarAviso(String mensaje) {
    _aviso = mensaje;
    _error = null;
    notifyListeners();
  }

  void mostrarError(String mensaje) {
    _error = mensaje;
    _aviso = null;
    notifyListeners();
  }

  /// Restaura una sesión previa usando el refresh token guardado.
  Future<void> iniciar() async {
    try {
      final guardado = await _almacen.leer();
      if (guardado != null) {
        final base = guardado['base_url']?.toString();
        if (base != null && base.isNotEmpty) cambiarBaseUrl(base);
        _dispositivoId = guardado['dispositivo_id']?.toString();
        final refresh = guardado['refresh_token']?.toString();
        if (refresh != null && refresh.isNotEmpty) {
          try {
            final sesion = await servicio.renovar(refresh);
            _sesion = sesion;
            _dispositivoId = sesion.dispositivo.id;
            await _guardarSesion(sesion);
            await _cargarConfiguracionSilenciosa();
            _iniciarTiempoReal();
          } on ApiException {
            await _limpiarSesionLocal();
          }
        }
      }
    } finally {
      _iniciando = false;
      notifyListeners();
    }
  }

  Future<void> iniciarSesion({
    required String usuario,
    required String password,
    required String nombreEquipo,
  }) async {
    _cargando = true;
    limpiarMensajes();
    notifyListeners();
    try {
      Sesion sesion;
      try {
        sesion = await servicio.iniciarSesion(
          usuario: usuario,
          password: password,
          nombreDispositivo: nombreEquipo,
          dispositivoId: _dispositivoId,
        );
      } on ApiException catch (error) {
        final id = error.detalles['dispositivo_id']?.toString();
        if (error.codigo == 'DISPOSITIVO_YA_REGISTRADO' && id != null) {
          sesion = await servicio.iniciarSesion(
            usuario: usuario,
            password: password,
            nombreDispositivo: nombreEquipo,
            dispositivoId: id,
          );
        } else {
          rethrow;
        }
      }
      _sesion = sesion;
      _dispositivoId = sesion.dispositivo.id;
      await _guardarSesion(sesion);
      await _tomarControlInicialSiLibre();
      await _cargarConfiguracionSilenciosa();
      _iniciarTiempoReal();
    } on ApiException catch (error) {
      _error = error.mensaje;
    } catch (error) {
      _error = 'No se pudo conectar con la API: $error';
    } finally {
      _cargando = false;
      notifyListeners();
    }
  }

  /// ADR-0006: el login no asigna autoridad. Si nadie la tiene, la PC la
  /// toma de forma explícita (D05). Con contraseña temporal no se intenta:
  /// el servidor solo permite cambiarla.
  Future<void> _tomarControlInicialSiLibre() async {
    final actual = _sesion;
    if (actual == null || actual.usuario.debeCambiarPassword) return;
    if (actual.control.estado != 'UNASSIGNED') return;
    try {
      _aplicarControl(
        await servicio.activarControlInicial(
          versionControl: actual.control.versionControl,
          cursorAplicado: actual.control.ultimoCursor,
        ),
      );
    } on ApiException catch (error) {
      // Otro dispositivo pudo tomarla a la vez: se muestra el estado real.
      if (error.codigo != 'CONTROL_YA_ASIGNADO') _aviso = error.mensaje;
      await refrescarControl();
    }
  }

  bool get debeCambiarPassword => _sesion?.usuario.debeCambiarPassword ?? false;

  Future<void> refrescarControl() async {
    if (_sesion == null) return;
    try {
      final control = await servicio.controlStatus();
      _aplicarControl(control);
    } on ApiException catch (error) {
      if (error.status == 401) return;
      mostrarError(error.mensaje);
    }
  }

  Future<void> refrescarConfiguracion() async {
    try {
      _configuracion = await servicio.configuracion();
      notifyListeners();
    } on ApiException catch (error) {
      mostrarError(error.mensaje);
    }
  }

  Future<void> _cargarConfiguracionSilenciosa() async {
    try {
      _configuracion = await servicio.configuracion();
    } on ApiException {
      // La pantalla de inicio mostrará el error si vuelve a fallar.
    }
  }

  Future<void> guardarConfiguracion(String nombre) async {
    final actual = _configuracion;
    if (actual == null) return;
    try {
      _configuracion = await servicio.editarConfiguracion(
        nombre: nombre,
        version: actual.version,
      );
      mostrarAviso('Configuración actualizada.');
    } on ApiException catch (error) {
      mostrarError(error.mensaje);
    }
  }

  Future<void> cerrarSesion({bool soloLocal = false}) async {
    if (await diarioVentas.pendiente() != null) {
      mostrarError(
        'Hay una venta sin verificar. Verifícala o descártala en Venta antes '
        'de cerrar la sesión.',
      );
      return;
    }
    if (!soloLocal) {
      try {
        await servicio.cerrarSesion();
      } on ApiException catch (error) {
        if (error.codigo == 'PENDIENTES_SINCRONIZACION') {
          mostrarError(error.mensaje);
          return;
        }
      } catch (_) {
        // Sin conexión: se permite cerrar solo en esta PC.
      }
    }
    await _limpiarSesionLocal();
    notifyListeners();
  }

  Future<void> _limpiarSesionLocal() async {
    await tiempoReal.detener();
    _sesion = null;
    _configuracion = null;
    api.limpiar();
    await _almacen.borrar();
  }

  Future<void> _guardarSesion(Sesion sesion) async {
    api.aplicarSesion(sesion);
    await _almacen.escribir({
      'base_url': _baseUrl,
      'dispositivo_id': sesion.dispositivo.id,
      'access_token': sesion.accessToken,
      'refresh_token': sesion.refreshToken,
    });
  }

  void _sesionRenovada(Sesion sesion) {
    _sesion = sesion;
    _dispositivoId = sesion.dispositivo.id;
    _guardarSesion(sesion);
    notifyListeners();
  }

  void _sesionExpirada() {
    tiempoReal.detener();
    _sesion = null;
    _configuracion = null;
    _almacen.borrar();
    _error = 'La sesión expiró. Vuelve a iniciar sesión.';
    notifyListeners();
  }

  void _aplicarControl(ControlInfo control) {
    final actual = _sesion;
    if (actual == null) return;
    _sesion = Sesion(
      accessToken: api.accessToken ?? actual.accessToken,
      refreshToken: api.refreshToken ?? actual.refreshToken,
      expiracion: actual.expiracion,
      usuario: actual.usuario,
      dispositivo: actual.dispositivo,
      control: control,
    );
    api.controlVersion = control.versionControl;
    _guardarSesion(_sesion!);
    notifyListeners();
  }

  void aplicarControlExterno(ControlInfo control) => _aplicarControl(control);
}
