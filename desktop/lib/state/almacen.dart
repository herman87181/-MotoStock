import 'dart:convert';
import 'dart:io';

import 'package:path_provider/path_provider.dart';

/// Persistencia simple en un archivo JSON del directorio de datos de la app.
///
/// Se guardan tokens de sesión, la URL base y el diario de ventas por
/// confirmar. Nunca contraseñas ni PIN.
class Almacen {
  Almacen({
    this.nombreArchivo = 'sesion.json',
    Future<Directory> Function()? directorio,
  }) : _directorio = directorio ?? getApplicationSupportDirectory;

  final String nombreArchivo;
  final Future<Directory> Function() _directorio;

  Future<File?> _archivo() async {
    try {
      final directorio = await _directorio();
      final carpeta = Directory('${directorio.path}/motostock');
      if (!await carpeta.exists()) {
        await carpeta.create(recursive: true);
        await _restringir(carpeta.path, '700');
      }
      return File('${carpeta.path}/$nombreArchivo');
    } catch (_) {
      return null;
    }
  }

  /// En Linux/macOS deja el archivo (tokens de sesión) solo para el usuario.
  /// En Windows el directorio de datos de la app ya está en el perfil del
  /// usuario, protegido por sus ACL.
  static Future<void> _restringir(String ruta, String modo) async {
    if (!(Platform.isLinux || Platform.isMacOS)) return;
    try {
      await Process.run('chmod', [modo, ruta]);
    } catch (_) {
      // Sin chmod disponible: se mantienen los permisos del sistema.
    }
  }

  /// Crea el archivo vacío y lo restringe antes de escribir datos en él, para
  /// que los tokens nunca queden legibles por otros usuarios.
  Future<void> _prepararPrivado(File archivo) async {
    if (!await archivo.exists()) await archivo.create();
    await _restringir(archivo.path, '600');
  }

  Future<Map<String, dynamic>?> leer() async {
    final archivo = await _archivo();
    if (archivo == null || !await archivo.exists()) return null;
    try {
      final contenido = await archivo.readAsString();
      final datos = jsonDecode(contenido);
      if (datos is Map<String, dynamic>) return datos;
    } catch (_) {
      // Archivo corrupto: se ignora y se vuelve a pedir inicio de sesión.
    }
    return null;
  }

  Future<void> escribir(Map<String, dynamic> datos) async {
    final archivo = await _archivo();
    if (archivo == null) return;
    try {
      await _prepararPrivado(archivo);
      await archivo.writeAsString(jsonEncode(datos));
    } catch (_) {
      // Sin persistencia disponible: la sesión sigue en memoria.
    }
  }

  /// Escribe y sincroniza a disco; lanza si no puede persistir.
  Future<void> escribirEstricto(Map<String, dynamic> datos) async {
    final archivo = await _archivo();
    if (archivo == null) {
      throw const FileSystemException('No hay directorio de datos disponible.');
    }
    await _prepararPrivado(archivo);
    await archivo.writeAsString(jsonEncode(datos), flush: true);
  }

  Future<void> borrar() async {
    final archivo = await _archivo();
    if (archivo == null) return;
    try {
      if (await archivo.exists()) await archivo.delete();
    } catch (_) {
      // Nada que borrar.
    }
  }
}
