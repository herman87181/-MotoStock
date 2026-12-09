import 'package:flutter/foundation.dart';

import '../datos/repositorio.dart';
import '../modelos.dart';

/// Estado global mínimo de MotoStock Lite: configuración y avisos de la UI.
/// No hay sesión, red ni autoridad comercial: la aplicación es local.
class AppState extends ChangeNotifier {
  AppState(this.repositorio);

  final Repositorio repositorio;

  Configuracion? _configuracion;
  bool _iniciando = true;
  String? _aviso;
  String? _error;

  Configuracion? get configuracion => _configuracion;
  bool get iniciando => _iniciando;
  String? get aviso => _aviso;
  String? get error => _error;

  Future<void> iniciar() async {
    _iniciando = true;
    _error = null;
    notifyListeners();
    try {
      _configuracion = await repositorio.configuracion();
    } catch (error) {
      _configuracion = null;
      _error = 'No se pudo abrir la base de datos local: $error';
    } finally {
      _iniciando = false;
      notifyListeners();
    }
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

  Future<void> guardarConfiguracion(String nombre) async {
    try {
      _configuracion = await repositorio.actualizarNombreNegocio(nombre);
      mostrarAviso('Nombre del negocio actualizado.');
    } catch (error) {
      mostrarError('$error');
    }
  }

  Future<String> crearCopia(String destino) {
    return repositorio.crearCopia(destino);
  }
}
