import 'dart:async';

import 'package:flutter/widgets.dart';

import 'app_state.dart';

/// Recarga una pantalla cuando el servidor avisa cambios de productos, stock o
/// ventas (WebSocket). Agrupa ráfagas de avisos en una sola recarga.
mixin RecargaPorAvisos<T extends StatefulWidget> on State<T> {
  AppState get estadoApp;

  Future<void> recargar();

  int _version = 0;
  Timer? _temporizador;

  void escucharAvisos() {
    _version = estadoApp.versionDatos;
    estadoApp.addListener(_alCambiar);
  }

  void dejarDeEscucharAvisos() {
    _temporizador?.cancel();
    estadoApp.removeListener(_alCambiar);
  }

  void _alCambiar() {
    if (estadoApp.versionDatos == _version) return;
    _version = estadoApp.versionDatos;
    _temporizador?.cancel();
    _temporizador = Timer(const Duration(milliseconds: 600), () {
      if (mounted) recargar();
    });
  }
}
