import 'dart:io';
import 'dart:typed_data';

import 'package:path_provider/path_provider.dart';

/// Guarda un archivo binario en Descargas (si existe) o en datos de la app.
/// Devuelve la ruta final para que la interfaz pueda mostrarla.
Future<String> guardarBytes(String nombre, Uint8List bytes) async {
  Directory destino;
  final home = Platform.environment['HOME'];
  final descargas = home == null ? null : Directory('$home/Descargas');
  final downloads = home == null ? null : Directory('$home/Downloads');
  if (descargas != null && await descargas.exists()) {
    destino = descargas;
  } else if (downloads != null && await downloads.exists()) {
    destino = downloads;
  } else {
    destino = await getApplicationSupportDirectory();
  }
  final carpeta = Directory('${destino.path}/MotoStock');
  if (!await carpeta.exists()) {
    await carpeta.create(recursive: true);
  }
  var archivo = File('${carpeta.path}/$nombre');
  if (await archivo.exists()) {
    final sello = DateTime.now()
        .toIso8601String()
        .replaceAll(':', '')
        .replaceAll('.', '');
    archivo = File('${carpeta.path}/$sello-$nombre');
  }
  await archivo.writeAsBytes(bytes);
  return archivo.path;
}
