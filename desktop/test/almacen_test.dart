import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:motostock_desktop/state/almacen.dart';

void main() {
  test('el archivo de sesión queda solo para el usuario (Linux)', () async {
    final temporal = await Directory.systemTemp.createTemp('almacen');
    addTearDown(() => temporal.delete(recursive: true));
    final almacen = Almacen(directorio: () async => temporal);

    await almacen.escribir({'refresh_token': 'x'});

    final archivo = File('${temporal.path}/motostock/sesion.json');
    final modo = (await archivo.stat()).mode & 0x1ff;
    expect(modo.toRadixString(8), '600');
    final carpeta = await Directory('${temporal.path}/motostock').stat();
    expect((carpeta.mode & 0x1ff).toRadixString(8), '700');
    expect(await almacen.leer(), {'refresh_token': 'x'});
  }, skip: Platform.isLinux ? false : 'Permisos POSIX solo en Linux');
}
