import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:motostock_lite/datos/error_datos.dart';
import 'package:motostock_lite/datos/repositorio.dart';
import 'package:motostock_lite/modelos.dart';
import 'package:path/path.dart' as p;
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  sqfliteFfiInit();

  late Directory carpeta;
  late Repositorio repo;

  setUp(() async {
    carpeta = await Directory.systemTemp.createTemp('motostock_lite_test_');
    repo = await Repositorio.abrir(
      ruta: p.join(carpeta.path, 'prueba.db'),
    );
  });

  tearDown(() async {
    try {
      await repo.cerrar();
    } catch (_) {
      // La prueba pudo cerrar el repositorio para simular una restauración.
    }
    await carpeta.delete(recursive: true);
  });

  Future<Categoria> crearCategoria([String nombre = 'Frenos']) {
    return repo.crearCategoria(nombre: nombre);
  }

  Future<Producto> crearProducto({
    required Categoria categoria,
    String nombre = 'Pastillas de freno',
    int precio = 4500,
    int stock = 0,
    int? minimo,
    String? marca,
    String? parte,
  }) {
    return repo.crearProducto(
      categoriaId: categoria.id,
      nombre: nombre,
      precioCentimos: precio,
      stockInicial: stock,
      stockMinimo: minimo,
      marca: marca,
      numeroParte: parte,
    );
  }

  Future<Database> abrirConexionExterna() async {
    return databaseFactoryFfi.openDatabase(
      repo.rutaBaseDatos,
      options: OpenDatabaseOptions(
        singleInstance: false,
        onConfigure: (db) async {
          await db.execute('PRAGMA foreign_keys = ON');
        },
      ),
    );
  }

  test('esquema inicial, claves foráneas y WAL', () async {
    final db = await databaseFactoryFfi.openDatabase(
      repo.rutaBaseDatos,
      options: OpenDatabaseOptions(readOnly: true, singleInstance: false),
    );
    try {
      final version = await db.rawQuery('PRAGMA user_version');
      expect(version.first.values.first, 1);
      final diario = await db.rawQuery('PRAGMA journal_mode');
      expect(diario.first.values.first.toString().toLowerCase(), 'wal');
      final integridad = await db.rawQuery('PRAGMA integrity_check');
      expect(integridad.first.values.first, 'ok');
      final tablas = await db.rawQuery(
        "SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name",
      );
      final nombres = tablas
          .map((fila) => fila['name'].toString())
          .toSet();
      expect(
        nombres,
        containsAll([
          'categorias',
          'productos',
          'movimientos',
          'configuracion',
        ]),
      );
    } finally {
      await db.close();
    }
  });

  test('configuración inicial y actualización del nombre', () async {
    final inicial = await repo.configuracion();
    expect(inicial.nombreNegocio, 'MotoStock');
    expect(inicial.rutaBaseDatos, repo.rutaBaseDatos);

    final actualizada = await repo.actualizarNombreNegocio('  Repuestos Lima  ');
    expect(actualizada.nombreNegocio, 'Repuestos Lima');

    await expectLater(
      repo.actualizarNombreNegocio('   '),
      throwsA(isA<ErrorDatos>()),
    );
  });

  test('categorías: nombre único sin distinguir mayúsculas', () async {
    final categoria = await crearCategoria('Frenos');
    expect(categoria.nombre, 'Frenos');
    expect(categoria.activo, isTrue);

    await expectLater(
      repo.crearCategoria(nombre: '  frenos  '),
      throwsA(
        isA<ErrorDatos>().having(
          (error) => error.codigo,
          'codigo',
          'CATEGORIA_DUPLICADA',
        ),
      ),
    );
    expect((await repo.categorias()).length, 1);
  });

  test('productos: código interno único y stock inicial con movimiento',
      () async {
    final categoria = await crearCategoria();
    final primero = await crearProducto(
      categoria: categoria,
      stock: 5,
    );
    final segundo = await crearProducto(
      categoria: categoria,
      nombre: 'Discos de freno',
      stock: 0,
    );

    expect(primero.codigoInterno, 'P000001');
    expect(segundo.codigoInterno, 'P000002');
    expect(primero.stockActual, 5);
    expect(segundo.stockActual, 0);

    final kardex = await repo.kardex(primero.id);
    expect(kardex.length, 1);
    expect(kardex.single.tipo, 'STOCK_INICIAL');
    expect(kardex.single.cantidad, 5);
    expect(kardex.single.stockAnterior, 0);
    expect(kardex.single.stockResultante, 5);
    expect(await repo.kardex(segundo.id), isEmpty);
  });

  test('salida y ajuste no permiten stock negativo y son atómicos', () async {
    final categoria = await crearCategoria();
    final producto = await crearProducto(categoria: categoria, stock: 3);

    await expectLater(
      repo.registrarSalida(
        productoId: producto.id,
        cantidad: 4,
        motivo: 'Pérdida',
      ),
      throwsA(isA<ErrorDatos>()),
    );
    expect((await repo.producto(producto.id)).stockActual, 3);
    expect((await repo.kardex(producto.id)).length, 1);

    await repo.registrarSalida(
      productoId: producto.id,
      cantidad: 3,
      motivo: 'Pérdida',
    );
    expect((await repo.producto(producto.id)).stockActual, 0);

    await expectLater(
      repo.registrarSalida(
        productoId: producto.id,
        cantidad: 1,
        motivo: 'Pérdida',
      ),
      throwsA(isA<ErrorDatos>()),
    );
    await expectLater(
      repo.registrarAjuste(
        productoId: producto.id,
        delta: -1,
        motivo: 'Conteo',
      ),
      throwsA(isA<ErrorDatos>()),
    );
    expect((await repo.producto(producto.id)).stockActual, 0);

    await repo.registrarAjuste(
      productoId: producto.id,
      delta: 3,
      motivo: 'Conteo físico',
    );
    expect((await repo.producto(producto.id)).stockActual, 3);

    await expectLater(
      repo.registrarAjuste(
        productoId: producto.id,
        delta: 0,
        motivo: 'Sin cambio',
      ),
      throwsA(isA<ErrorDatos>()),
    );
    await expectLater(
      repo.registrarSalida(
        productoId: producto.id,
        cantidad: 1,
        motivo: '   ',
      ),
      throwsA(isA<ErrorDatos>()),
    );
  });

  test('movimientos, código y stock directo son inmutables en SQLite',
      () async {
    final categoria = await crearCategoria();
    final producto = await crearProducto(categoria: categoria, stock: 2);
    final db = await abrirConexionExterna();
    try {
      final movimientos = await db.query('movimientos');
      final movimientoId = movimientos.single['id'] as String;

      await expectLater(
        db.update(
          'movimientos',
          {'motivo': 'alterado'},
          where: 'id = ?',
          whereArgs: [movimientoId],
        ),
        throwsA(isA<DatabaseException>()),
      );
      await expectLater(
        db.delete('movimientos', where: 'id = ?', whereArgs: [movimientoId]),
        throwsA(isA<DatabaseException>()),
      );
      await expectLater(
        db.update(
          'productos',
          {'codigo_interno': 'OTRO'},
          where: 'id = ?',
          whereArgs: [producto.id],
        ),
        throwsA(isA<DatabaseException>()),
      );
      await expectLater(
        db.update(
          'productos',
          {'stock_actual': 99},
          where: 'id = ?',
          whereArgs: [producto.id],
        ),
        throwsA(isA<DatabaseException>()),
      );
    } finally {
      await db.close();
    }
    expect((await repo.producto(producto.id)).stockActual, 2);
    expect((await repo.kardex(producto.id)).length, 1);
  });

  test('categoría no se desactiva con productos activos', () async {
    final categoria = await crearCategoria('Eléctrico');
    final producto = await crearProducto(categoria: categoria, stock: 1);

    await expectLater(
      repo.cambiarEstadoCategoria(categoria.id, activo: false),
      throwsA(
        isA<ErrorDatos>().having(
          (error) => error.codigo,
          'codigo',
          'CATEGORIA_CON_PRODUCTOS_ACTIVOS',
        ),
      ),
    );

    await repo.cambiarEstadoProducto(producto.id, activo: false);
    await repo.cambiarEstadoCategoria(categoria.id, activo: false);
    expect((await repo.categorias()).single.activo, isFalse);

    await expectLater(
      repo.cambiarEstadoProducto(producto.id, activo: true),
      throwsA(isA<ErrorDatos>()),
    );

    await repo.cambiarEstadoCategoria(categoria.id, activo: true);
    await repo.cambiarEstadoProducto(producto.id, activo: true);
    expect((await repo.producto(producto.id)).activo, isTrue);
  });

  test('editar producto no altera código ni stock', () async {
    final categoria = await crearCategoria('Motor');
    final otra = await crearCategoria('Transmisión');
    final producto = await crearProducto(
      categoria: categoria,
      stock: 4,
      nombre: 'Bujía',
    );

    final editado = await repo.editarProducto(
      id: producto.id,
      categoriaId: otra.id,
      nombre: 'Bujía iridio',
      precioCentimos: 9900,
      stockMinimo: 2,
      marca: 'NGK',
    );

    expect(editado.nombre, 'Bujía iridio');
    expect(editado.categoriaId, otra.id);
    expect(editado.precioVentaCentimos, 9900);
    expect(editado.stockActual, 4);
    expect(editado.codigoInterno, producto.codigoInterno);
    expect((await repo.kardex(producto.id)).length, 1);
  });

  test('resumen, alertas, búsqueda y filtros de inventario', () async {
    final categoria = await crearCategoria('Frenos');
    final agotado = await crearProducto(
      categoria: categoria,
      nombre: 'Pastilla delantera',
      precio: 3000,
      stock: 0,
      minimo: 2,
      marca: 'Brembo',
    );
    final bajo = await crearProducto(
      categoria: categoria,
      nombre: 'Pastilla trasera',
      precio: 2000,
      stock: 1,
      minimo: 2,
      parte: 'FT-200',
    );
    final sano = await crearProducto(
      categoria: categoria,
      nombre: 'Disco ventilado',
      precio: 12000,
      stock: 8,
      minimo: 2,
    );
    final inactivo = await crearProducto(
      categoria: categoria,
      nombre: 'Pastilla antigua',
      precio: 1000,
      stock: 0,
    );
    await repo.cambiarEstadoProducto(inactivo.id, activo: false);

    final resumen = await repo.resumen();
    expect(resumen.productosActivos, 3);
    expect(resumen.productosTotales, 4);
    expect(resumen.unidadesTotales, 9);
    expect(
      resumen.valorCentimos,
      0 * 3000 + 1 * 2000 + 8 * 12000,
    );
    expect(resumen.stockBajo, 2);
    expect(resumen.agotados, 1);

    final alertas = await repo.alertasStock();
    expect(
      alertas.map((item) => item.productoId).toSet(),
      {agotado.id, bajo.id},
    );

    final agotados = await repo.inventario(agotado: true);
    expect(agotados.map((item) => item.productoId), [agotado.id]);

    final porMarca = await repo.inventario(buscar: 'brembo');
    expect(porMarca.single.productoId, agotado.id);

    final porParte = await repo.inventario(buscar: 'FT-200');
    expect(porParte.single.productoId, bajo.id);

    final activos = await repo.productos(activo: true);
    expect(activos.any((item) => item.id == inactivo.id), isFalse);

    final porCodigo = await repo.productos(buscar: sano.codigoInterno);
    expect(porCodigo.single.id, sano.id);
  });

  test('movimientos globales con filtro por tipo y búsqueda', () async {
    final categoria = await crearCategoria();
    final producto = await crearProducto(
      categoria: categoria,
      nombre: 'Cadena',
      stock: 5,
    );
    await repo.registrarEntrada(
      productoId: producto.id,
      cantidad: 2,
      proveedor: 'Proveedor Central',
    );
    await repo.registrarSalida(
      productoId: producto.id,
      cantidad: 1,
      motivo: 'Venta mostrador',
    );

    final todos = await repo.movimientos();
    expect(todos.length, 3);
    expect(todos.first.tipo, 'SALIDA');

    final salidas = await repo.movimientos(tipo: 'SALIDA');
    expect(salidas.single.cantidad, -1);

    final porProveedor = await repo.movimientos(buscar: 'central');
    expect(porProveedor.single.tipo, 'ENTRADA');

    final porMotivo = await repo.movimientos(buscar: 'mostrador');
    expect(porMotivo.single.tipo, 'SALIDA');
  });

  test('restricciones de tipo entero y claves foráneas en SQLite', () async {
    final categoria = await crearCategoria();
    final db = await abrirConexionExterna();
    try {
      final ahora = DateTime.now().toUtc().toIso8601String();
      await expectLater(
        db.insert('productos', {
          'id': 'producto-invalido',
          'categoria_id': categoria.id,
          'codigo_interno': 'PX1',
          'nombre': 'Precio decimal',
          'precio_venta_centimos': 12.5,
          'stock_actual': 0,
          'activo': 1,
          'creado_en': ahora,
          'actualizado_en': ahora,
        }),
        throwsA(isA<DatabaseException>()),
      );

      await expectLater(
        db.insert('productos', {
          'id': 'producto-sin-categoria',
          'categoria_id': 'no-existe',
          'codigo_interno': 'PX2',
          'nombre': 'Sin categoría',
          'precio_venta_centimos': 100,
          'stock_actual': 0,
          'activo': 1,
          'creado_en': ahora,
          'actualizado_en': ahora,
        }),
        throwsA(isA<DatabaseException>()),
      );
    } finally {
      await db.close();
    }
  });

  test('copia de seguridad consistente y verificada', () async {
    final categoria = await crearCategoria();
    final producto = await crearProducto(categoria: categoria, stock: 7);
    await repo.registrarEntrada(
      productoId: producto.id,
      cantidad: 3,
      motivo: 'Reposición',
    );

    final destino = p.join(carpeta.path, 'respaldo.db');
    final ruta = await repo.crearCopia(destino);
    expect(ruta, destino);
    expect(await File(destino).exists(), isTrue);
    expect(
      carpeta.listSync().where((e) => e.path.contains('.tmp-')),
      isEmpty,
    );

    final copia = await databaseFactoryFfi.openDatabase(
      destino,
      options: OpenDatabaseOptions(readOnly: true, singleInstance: false),
    );
    try {
      final integridad = await copia.rawQuery('PRAGMA integrity_check');
      expect(integridad.first.values.first, 'ok');
      final productos = await copia.rawQuery('SELECT stock_actual FROM productos');
      expect(productos.single['stock_actual'], 10);
      final movimientos = await copia.rawQuery('SELECT COUNT(*) AS total FROM movimientos');
      expect(movimientos.first['total'], 2);
    } finally {
      await copia.close();
    }

    await repo.registrarSalida(
      productoId: producto.id,
      cantidad: 2,
      motivo: 'Venta',
    );
    expect((await repo.producto(producto.id)).stockActual, 8);

    await expectLater(
      repo.crearCopia(repo.rutaBaseDatos),
      throwsA(isA<ErrorDatos>()),
    );
  });

  test('el stock no se puede modificar sin movimiento mediante SQL', () async {
    final categoria = await crearCategoria();
    final producto = await crearProducto(categoria: categoria, stock: 1);
    final db = await abrirConexionExterna();
    try {
      await expectLater(
        db.rawUpdate(
          'UPDATE productos SET stock_actual = 5 WHERE id = ?',
          [producto.id],
        ),
        throwsA(isA<DatabaseException>()),
      );
    } finally {
      await db.close();
    }
    expect((await repo.producto(producto.id)).stockActual, 1);
  });

  test('reabrir la misma base conserva datos y versión', () async {
    final categoria = await crearCategoria();
    await crearProducto(categoria: categoria, stock: 4);
    final ruta = repo.rutaBaseDatos;
    await repo.cerrar();

    repo = await Repositorio.abrir(ruta: ruta);
    final categorias = await repo.categorias();
    final productos = await repo.productos();
    expect(categorias.single.nombre, 'Frenos');
    expect(productos.single.stockActual, 4);
    expect((await repo.kardex(productos.single.id)).length, 1);
  });

  test('restaurar una copia reemplazando la base', () async {
    final categoria = await crearCategoria();
    final producto = await crearProducto(categoria: categoria, stock: 7);
    final respaldo = p.join(carpeta.path, 'restauracion.db');
    await repo.crearCopia(respaldo);

    await crearProducto(
      categoria: categoria,
      nombre: 'Producto posterior al respaldo',
      stock: 1,
    );
    expect((await repo.productos()).length, 2);

    final ruta = repo.rutaBaseDatos;
    await repo.cerrar();
    for (final sufijo in ['', '-wal', '-shm']) {
      final archivo = File('$ruta$sufijo');
      if (await archivo.exists()) await archivo.delete();
    }
    await File(respaldo).copy(ruta);

    repo = await Repositorio.abrir(ruta: ruta);
    final productos = await repo.productos();
    expect(productos.length, 1);
    expect(productos.single.id, producto.id);
    expect(productos.single.stockActual, 7);
    expect((await repo.kardex(producto.id)).length, 1);
  });

  test('importes en céntimos y redondeo sin coma flotante', () {
    expect(soles(123456), 'S/ 1,234.56');
    expect(soles(-5), '-S/ 0.05');
    expect(solesEditable(50), '0.50');
    expect(centimosDesdeTexto('12.34'), 1234);
    expect(centimosDesdeTexto('12,3'), 1230);
    expect(centimosDesdeTexto('0.5'), 50);
    expect(centimosDesdeTexto('1.234'), isNull);
    expect(centimosDesdeTexto('abc'), isNull);
    expect(etiquetaMovimiento('STOCK_INICIAL'), 'Stock inicial');
    expect(etiquetaMovimiento('SALIDA'), 'Salida');
  });
}
