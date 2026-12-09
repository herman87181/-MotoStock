import 'dart:io';
import 'dart:math';

import 'package:path/path.dart' as p;
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import '../modelos.dart';
import 'base_datos.dart';
import 'error_datos.dart';

/// Acceso local a MotoStock Lite. Toda mutación de stock ocurre dentro de una
/// transacción junto con su movimiento de inventario.
class Repositorio {
  Repositorio._(this._db, this.rutaBaseDatos, this._fabrica);

  final Database _db;
  final String rutaBaseDatos;
  final DatabaseFactory _fabrica;

  /// [sinAislado] existe para las pruebas de widgets, que no pueden esperar
  /// mensajes de otro aislado. La aplicación siempre usa el aislado.
  static Future<Repositorio> abrir({
    String? ruta,
    bool sinAislado = false,
  }) async {
    final rutaFinal = ruta ?? await rutaBaseDatosApp();
    final fabrica = sinAislado
        ? databaseFactoryFfiNoIsolate
        : databaseFactoryFfi;
    final db = await abrirBaseDatos(rutaFinal, fabrica: fabrica);
    return Repositorio._(db, rutaFinal, fabrica);
  }

  Future<void> cerrar() => _db.close();

  // ---------------------------------------------------------------------------
  // Configuración
  // ---------------------------------------------------------------------------

  Future<Configuracion> configuracion() => _ejecutar(() async {
    final filas = await _db.query('configuracion');
    final valores = <String, String>{
      for (final fila in filas)
        fila['clave']! as String: fila['valor']! as String,
    };
    return Configuracion(
      nombreNegocio: valores['nombre_negocio'] ?? 'MotoStock',
      rutaBaseDatos: rutaBaseDatos,
    );
  });

  Future<Configuracion> actualizarNombreNegocio(String nombre) =>
      _ejecutar(() async {
        final limpio = nombre.trim();
        if (limpio.isEmpty) {
          throw ErrorDatos('El nombre del negocio es obligatorio.');
        }
        if (limpio.length > 120) {
          throw ErrorDatos('El nombre del negocio no debe superar 120 caracteres.');
        }
        await _db.transaction((txn) async {
          await txn.insert(
            'configuracion',
            {'clave': 'nombre_negocio', 'valor': limpio},
            conflictAlgorithm: ConflictAlgorithm.replace,
          );
        });
        return configuracion();
      });

  // ---------------------------------------------------------------------------
  // Categorías
  // ---------------------------------------------------------------------------

  Future<List<Categoria>> categorias({
    bool? activo,
    String? buscar,
  }) => _ejecutar(() async {
    final condiciones = <String>[];
    final argumentos = <Object?>[];
    if (activo != null) {
      condiciones.add('c.activo = ?');
      argumentos.add(activo ? 1 : 0);
    }
    final texto = buscar?.trim() ?? '';
    if (texto.isNotEmpty) {
      condiciones.add("(c.nombre LIKE ? OR COALESCE(c.descripcion, '') LIKE ?)");
      argumentos.addAll(['%$texto%', '%$texto%']);
    }
    final donde = condiciones.isEmpty ? '' : 'WHERE ${condiciones.join(' AND ')}';
    final filas = await _db.rawQuery('''
SELECT c.*,
  (SELECT COUNT(*) FROM productos p
    WHERE p.categoria_id = c.id AND p.activo = 1) AS productos_activos,
  (SELECT COUNT(*) FROM productos p
    WHERE p.categoria_id = c.id) AS productos_totales
FROM categorias c
$donde
ORDER BY c.activo DESC, c.nombre COLLATE NOCASE
''', argumentos);
    return filas.map(_categoriaDesde).toList();
  });

  Future<Categoria> crearCategoria({
    required String nombre,
    String? descripcion,
  }) => _ejecutar(() async {
    final limpio = _validarNombreCategoria(nombre);
    final id = _nuevoId();
    final ahora = _ahora();
    await _db.transaction((txn) async {
      await txn.insert('categorias', {
        'id': id,
        'nombre': limpio,
        'descripcion': _textoOpcional(descripcion),
        'activo': 1,
        'creado_en': ahora,
        'actualizado_en': ahora,
      });
    });
    return _categoriaPorId(id);
  });

  Future<Categoria> editarCategoria({
    required String id,
    required String nombre,
    String? descripcion,
  }) => _ejecutar(() async {
    final limpio = _validarNombreCategoria(nombre);
    final filas = await _db.update(
      'categorias',
      {
        'nombre': limpio,
        'descripcion': _textoOpcional(descripcion),
        'actualizado_en': _ahora(),
      },
      where: 'id = ?',
      whereArgs: [id],
    );
    if (filas != 1) throw ErrorDatos('La categoría no existe.');
    return _categoriaPorId(id);
  });

  Future<void> cambiarEstadoCategoria(String id, {required bool activo}) =>
      _ejecutar(() async {
        await _db.transaction((txn) async {
          if (!activo) {
            final filas = await txn.rawQuery(
              'SELECT COUNT(*) AS total FROM productos '
              'WHERE categoria_id = ? AND activo = 1',
              [id],
            );
            if (_enteroDe(filas.first, 'total') > 0) {
              throw ErrorDatos(
                'No puedes desactivar una categoría con productos activos. '
                'Reasigna o desactiva esos productos primero.',
                codigo: 'CATEGORIA_CON_PRODUCTOS_ACTIVOS',
              );
            }
          }
          final actualizadas = await txn.update(
            'categorias',
            {'activo': activo ? 1 : 0, 'actualizado_en': _ahora()},
            where: 'id = ?',
            whereArgs: [id],
          );
          if (actualizadas != 1) {
            throw ErrorDatos('La categoría no existe.');
          }
        });
      });

  Future<Categoria> _categoriaPorId(String id) async {
    final filas = await _db.rawQuery('''
SELECT c.*,
  (SELECT COUNT(*) FROM productos p
    WHERE p.categoria_id = c.id AND p.activo = 1) AS productos_activos,
  (SELECT COUNT(*) FROM productos p
    WHERE p.categoria_id = c.id) AS productos_totales
FROM categorias c WHERE c.id = ?
''', [id]);
    if (filas.isEmpty) throw ErrorDatos('La categoría no existe.');
    return _categoriaDesde(filas.first);
  }

  // ---------------------------------------------------------------------------
  // Productos
  // ---------------------------------------------------------------------------

  Future<List<Producto>> productos({
    String? buscar,
    String? categoriaId,
    bool? activo,
  }) => _ejecutar(() async {
    final condiciones = <String>[];
    final argumentos = <Object?>[];
    final texto = buscar?.trim() ?? '';
    if (texto.isNotEmpty) {
      final patron = '%$texto%';
      condiciones.add(
        "(p.nombre LIKE ? OR p.codigo_interno LIKE ? OR "
        "COALESCE(p.marca, '') LIKE ? OR COALESCE(p.numero_parte, '') LIKE ?)",
      );
      argumentos.addAll([patron, patron, patron, patron]);
    }
    if (categoriaId != null) {
      condiciones.add('p.categoria_id = ?');
      argumentos.add(categoriaId);
    }
    if (activo != null) {
      condiciones.add('p.activo = ?');
      argumentos.add(activo ? 1 : 0);
    }
    final donde = condiciones.isEmpty ? '' : 'WHERE ${condiciones.join(' AND ')}';
    final filas = await _db.rawQuery('''
SELECT p.*, c.nombre AS categoria_nombre
FROM productos p
JOIN categorias c ON c.id = p.categoria_id
$donde
ORDER BY p.activo DESC, p.nombre COLLATE NOCASE
''', argumentos);
    return filas.map(_productoDesde).toList();
  });

  Future<Producto> producto(String id) => _ejecutar(() async {
    final filas = await _db.rawQuery('''
SELECT p.*, c.nombre AS categoria_nombre
FROM productos p
JOIN categorias c ON c.id = p.categoria_id
WHERE p.id = ?
''', [id]);
    if (filas.isEmpty) throw ErrorDatos('El producto no existe.');
    return _productoDesde(filas.first);
  });

  Future<Producto> crearProducto({
    required String categoriaId,
    required String nombre,
    required int precioCentimos,
    int stockInicial = 0,
    String? marca,
    String? numeroParte,
    String? descripcion,
    int? stockMinimo,
  }) => _ejecutar(() async {
    final limpio = _validarProducto(
      nombre: nombre,
      precioCentimos: precioCentimos,
      stockMinimo: stockMinimo,
      marca: marca,
      numeroParte: numeroParte,
      descripcion: descripcion,
    );
    if (stockInicial < 0) {
      throw ErrorDatos('El stock inicial no puede ser negativo.');
    }
    final id = _nuevoId();
    await _db.transaction((txn) async {
      final categoria = await txn.query(
        'categorias',
        columns: ['id'],
        where: 'id = ? AND activo = 1',
        whereArgs: [categoriaId],
      );
      if (categoria.isEmpty) {
        throw ErrorDatos('La categoría no existe o está inactiva.');
      }
      final codigo = await _siguienteCodigo(txn);
      final ahora = _ahora();
      await txn.insert('productos', {
        'id': id,
        'categoria_id': categoriaId,
        'codigo_interno': codigo,
        'nombre': limpio.nombre,
        'marca': limpio.marca,
        'numero_parte': limpio.numeroParte,
        'descripcion': limpio.descripcion,
        'precio_venta_centimos': precioCentimos,
        'stock_actual': 0,
        'stock_minimo': stockMinimo,
        'activo': 1,
        'creado_en': ahora,
        'actualizado_en': ahora,
      });
      if (stockInicial > 0) {
        await _registrarMovimiento(
          txn,
          productoId: id,
          tipo: 'STOCK_INICIAL',
          cantidad: stockInicial,
          motivo: 'Stock inicial',
        );
      }
    });
    return producto(id);
  });

  Future<Producto> editarProducto({
    required String id,
    required String categoriaId,
    required String nombre,
    required int precioCentimos,
    String? marca,
    String? numeroParte,
    String? descripcion,
    int? stockMinimo,
  }) => _ejecutar(() async {
    final limpio = _validarProducto(
      nombre: nombre,
      precioCentimos: precioCentimos,
      stockMinimo: stockMinimo,
      marca: marca,
      numeroParte: numeroParte,
      descripcion: descripcion,
    );
    await _db.transaction((txn) async {
      final categoria = await txn.query(
        'categorias',
        columns: ['id'],
        where: 'id = ? AND activo = 1',
        whereArgs: [categoriaId],
      );
      if (categoria.isEmpty) {
        throw ErrorDatos('La categoría no existe o está inactiva.');
      }
      final filas = await txn.update(
        'productos',
        {
          'categoria_id': categoriaId,
          'nombre': limpio.nombre,
          'marca': limpio.marca,
          'numero_parte': limpio.numeroParte,
          'descripcion': limpio.descripcion,
          'precio_venta_centimos': precioCentimos,
          'stock_minimo': stockMinimo,
          'actualizado_en': _ahora(),
        },
        where: 'id = ?',
        whereArgs: [id],
      );
      if (filas != 1) throw ErrorDatos('El producto no existe.');
    });
    return producto(id);
  });

  Future<void> cambiarEstadoProducto(String id, {required bool activo}) =>
      _ejecutar(() async {
        await _db.transaction((txn) async {
          final filas = await txn.rawQuery('''
SELECT p.id, p.categoria_id, c.activo AS categoria_activa
FROM productos p
JOIN categorias c ON c.id = p.categoria_id
WHERE p.id = ?
''', [id]);
          if (filas.isEmpty) throw ErrorDatos('El producto no existe.');
          if (activo && _enteroDe(filas.first, 'categoria_activa') != 1) {
            throw ErrorDatos(
              'La categoría del producto está inactiva. Actívala primero.',
            );
          }
          await txn.update(
            'productos',
            {'activo': activo ? 1 : 0, 'actualizado_en': _ahora()},
            where: 'id = ?',
            whereArgs: [id],
          );
        });
      });

  // ---------------------------------------------------------------------------
  // Inventario y movimientos
  // ---------------------------------------------------------------------------

  Future<ResumenInventario> resumen() => _ejecutar(() async {
    final productos = await _db.rawQuery('''
SELECT COUNT(*) AS total,
       COALESCE(SUM(stock_actual), 0) AS unidades,
       COALESCE(SUM(stock_actual * precio_venta_centimos), 0) AS valor
FROM productos WHERE activo = 1
''');
    final totales = await _db.rawQuery(
      'SELECT COUNT(*) AS total FROM productos',
    );
    final categorias = await _db.rawQuery(
      'SELECT COUNT(*) AS total FROM categorias WHERE activo = 1',
    );
    final alertas = await _db.rawQuery('''
SELECT
  COALESCE(SUM(CASE WHEN stock_actual = 0 THEN 1 ELSE 0 END), 0) AS agotados,
  COALESCE(SUM(CASE WHEN stock_actual = 0 OR
    (stock_minimo IS NOT NULL AND stock_actual <= stock_minimo)
    THEN 1 ELSE 0 END), 0) AS bajos
FROM productos WHERE activo = 1
''');
    return ResumenInventario(
      productosActivos: _enteroDe(productos.first, 'total'),
      productosTotales: _enteroDe(totales.first, 'total'),
      categoriasActivas: _enteroDe(categorias.first, 'total'),
      unidadesTotales: _enteroDe(productos.first, 'unidades'),
      valorCentimos: _enteroDe(productos.first, 'valor'),
      stockBajo: _enteroDe(alertas.first, 'bajos'),
      agotados: _enteroDe(alertas.first, 'agotados'),
    );
  });

  Future<List<InventarioItem>> inventario({
    String? buscar,
    bool stockBajo = false,
    bool agotado = false,
  }) => _ejecutar(() async {
    final condiciones = <String>[];
    final argumentos = <Object?>[];
    final texto = buscar?.trim() ?? '';
    if (texto.isNotEmpty) {
      final patron = '%$texto%';
      condiciones.add(
        "(p.nombre LIKE ? OR p.codigo_interno LIKE ? OR "
        "COALESCE(p.marca, '') LIKE ? OR COALESCE(p.numero_parte, '') LIKE ?)",
      );
      argumentos.addAll([patron, patron, patron, patron]);
    }
    if (agotado) {
      condiciones.add('p.activo = 1 AND p.stock_actual = 0');
    } else if (stockBajo) {
      condiciones.add(
        'p.activo = 1 AND (p.stock_actual = 0 OR '
        '(p.stock_minimo IS NOT NULL AND p.stock_actual <= p.stock_minimo))',
      );
    }
    final donde = condiciones.isEmpty ? '' : 'WHERE ${condiciones.join(' AND ')}';
    final filas = await _db.rawQuery('''
SELECT p.id, p.codigo_interno, p.nombre, p.precio_venta_centimos,
       p.stock_actual, p.stock_minimo, p.activo,
       c.nombre AS categoria_nombre
FROM productos p
JOIN categorias c ON c.id = p.categoria_id
$donde
ORDER BY p.activo DESC,
         CASE WHEN p.stock_actual = 0 THEN 0
              WHEN p.stock_minimo IS NOT NULL AND p.stock_actual <= p.stock_minimo
              THEN 1 ELSE 2 END,
         p.nombre COLLATE NOCASE
''', argumentos);
    return filas.map(_inventarioDesde).toList();
  });

  Future<List<InventarioItem>> alertasStock() => inventario(stockBajo: true);

  Future<List<KardexItem>> kardex(String productoId) => _ejecutar(() async {
    final filas = await _db.rawQuery('''
SELECT m.*, p.nombre AS producto_nombre, p.codigo_interno
FROM movimientos m
JOIN productos p ON p.id = m.producto_id
WHERE m.producto_id = ?
ORDER BY m.creado_en DESC, m.rowid DESC
''', [productoId]);
    return filas.map(_kardexDesde).toList();
  });

  Future<List<KardexItem>> movimientos({
    String? buscar,
    String? tipo,
    int limite = 500,
  }) => _ejecutar(() async {
    final condiciones = <String>[];
    final argumentos = <Object?>[];
    final texto = buscar?.trim() ?? '';
    if (texto.isNotEmpty) {
      final patron = '%$texto%';
      condiciones.add(
        "(p.nombre LIKE ? OR p.codigo_interno LIKE ? OR "
        "COALESCE(m.motivo, '') LIKE ? OR COALESCE(m.proveedor, '') LIKE ?)",
      );
      argumentos.addAll([patron, patron, patron, patron]);
    }
    if (tipo != null && tipo.isNotEmpty) {
      condiciones.add('m.tipo = ?');
      argumentos.add(tipo);
    }
    final donde = condiciones.isEmpty ? '' : 'WHERE ${condiciones.join(' AND ')}';
    argumentos.add(limite);
    final filas = await _db.rawQuery('''
SELECT m.*, p.nombre AS producto_nombre, p.codigo_interno
FROM movimientos m
JOIN productos p ON p.id = m.producto_id
$donde
ORDER BY m.creado_en DESC, m.rowid DESC
LIMIT ?
''', argumentos);
    return filas.map(_kardexDesde).toList();
  });

  Future<void> registrarEntrada({
    required String productoId,
    required int cantidad,
    String? motivo,
    String? proveedor,
  }) => _ejecutar(() async {
    if (cantidad <= 0) {
      throw ErrorDatos('La cantidad debe ser un entero mayor que cero.');
    }
    await _db.transaction((txn) async {
      await _registrarMovimiento(
        txn,
        productoId: productoId,
        tipo: 'ENTRADA',
        cantidad: cantidad,
        motivo: _textoOpcional(motivo),
        proveedor: _textoOpcional(proveedor),
      );
    });
  });

  Future<void> registrarSalida({
    required String productoId,
    required int cantidad,
    required String motivo,
  }) => _ejecutar(() async {
    if (cantidad <= 0) {
      throw ErrorDatos('La cantidad debe ser un entero mayor que cero.');
    }
    final limpio = _textoOpcional(motivo);
    if (limpio == null) throw ErrorDatos('El motivo es obligatorio.');
    await _db.transaction((txn) async {
      await _registrarMovimiento(
        txn,
        productoId: productoId,
        tipo: 'SALIDA',
        cantidad: -cantidad,
        motivo: limpio,
      );
    });
  });

  Future<void> registrarAjuste({
    required String productoId,
    required int delta,
    required String motivo,
  }) => _ejecutar(() async {
    if (delta == 0) {
      throw ErrorDatos('El ajuste no puede ser cero.');
    }
    final limpio = _textoOpcional(motivo);
    if (limpio == null) throw ErrorDatos('El motivo es obligatorio.');
    await _db.transaction((txn) async {
      await _registrarMovimiento(
        txn,
        productoId: productoId,
        tipo: 'AJUSTE',
        cantidad: delta,
        motivo: limpio,
      );
    });
  });

  Future<void> _registrarMovimiento(
    Transaction txn, {
    required String productoId,
    required String tipo,
    required int cantidad,
    String? motivo,
    String? proveedor,
  }) async {
    final filas = await txn.query(
      'productos',
      columns: ['stock_actual'],
      where: 'id = ?',
      whereArgs: [productoId],
    );
    if (filas.isEmpty) throw ErrorDatos('El producto no existe.');
    final anterior = _enteroDe(filas.first, 'stock_actual');
    final resultante = anterior + cantidad;
    if (resultante < 0) {
      throw ErrorDatos(
        'No hay stock suficiente (disponible: $anterior).',
      );
    }
    if (tipo == 'SALIDA' || tipo == 'AJUSTE') {
      if (motivo == null || motivo.trim().isEmpty) {
        throw ErrorDatos('El motivo es obligatorio.');
      }
    }
    await txn.insert('movimientos', {
      'id': _nuevoId(),
      'producto_id': productoId,
      'tipo': tipo,
      'cantidad': cantidad,
      'stock_anterior': anterior,
      'stock_resultante': resultante,
      'motivo': motivo?.trim(),
      'proveedor': proveedor?.trim(),
      'creado_en': _ahora(),
    });
    final actualizados = await txn.update(
      'productos',
      {'stock_actual': resultante, 'actualizado_en': _ahora()},
      where: 'id = ?',
      whereArgs: [productoId],
    );
    if (actualizados != 1) {
      throw ErrorDatos('No se pudo actualizar el stock del producto.');
    }
  }

  // ---------------------------------------------------------------------------
  // Copia de seguridad
  // ---------------------------------------------------------------------------

  /// Crea una copia consistente con `VACUUM INTO`, verifica su integridad y la
  /// mueve a [destino]. No copia archivos -wal/-shm abiertos a mano.
  Future<String> crearCopia(String destino) => _ejecutar(() async {
    final limpio = destino.trim();
    if (limpio.isEmpty) {
      throw ErrorDatos('Elige una ubicación para la copia de seguridad.');
    }
    final normalDestino = p.normalize(p.absolute(limpio));
    final normalOrigen = p.normalize(p.absolute(rutaBaseDatos));
    if (p.equals(normalDestino, normalOrigen)) {
      throw ErrorDatos(
        'No puedes guardar la copia sobre la base de datos en uso.',
      );
    }
    final archivoDestino = File(normalDestino);
    await archivoDestino.parent.create(recursive: true);
    final temporal = File(
      '$normalDestino.tmp-${DateTime.now().microsecondsSinceEpoch}',
    );
    if (await temporal.exists()) await temporal.delete();
    try {
      final escapado = temporal.path.replaceAll("'", "''");
      await _db.execute("VACUUM INTO '$escapado'");
      final copia = await _fabrica.openDatabase(
        temporal.path,
        options: OpenDatabaseOptions(
          readOnly: true,
          singleInstance: false,
        ),
      );
      try {
        final integridad = await copia.rawQuery('PRAGMA integrity_check');
        final resultado = integridad.isEmpty
            ? ''
            : integridad.first.values.first.toString();
        if (resultado != 'ok') {
          throw ErrorDatos(
            'La copia no pasó la verificación de integridad de SQLite.',
          );
        }
      } finally {
        await copia.close();
      }
      if (await archivoDestino.exists()) await archivoDestino.delete();
      await temporal.rename(archivoDestino.path);
      return archivoDestino.path;
    } catch (error) {
      if (await temporal.exists()) {
        try {
          await temporal.delete();
        } catch (_) {
          // La limpieza del temporal no debe ocultar el error original.
        }
      }
      rethrow;
    }
  });

  // ---------------------------------------------------------------------------
  // Utilidades internas
  // ---------------------------------------------------------------------------

  Future<T> _ejecutar<T>(Future<T> Function() accion) async {
    try {
      return await accion();
    } on ErrorDatos {
      rethrow;
    } catch (error) {
      throw _traducirError(error);
    }
  }

  ErrorDatos _traducirError(Object error) {
    final texto = error.toString();
    if (texto.contains('UNIQUE constraint failed: categorias.nombre')) {
      return ErrorDatos(
        'Ya existe una categoría con ese nombre.',
        codigo: 'CATEGORIA_DUPLICADA',
      );
    }
    if (texto.contains('UNIQUE constraint failed: productos.codigo_interno')) {
      return ErrorDatos(
        'El código interno ya existe. Vuelve a intentarlo.',
        codigo: 'CODIGO_DUPLICADO',
      );
    }
    if (texto.contains('CATEGORIA_CON_PRODUCTOS_ACTIVOS')) {
      return ErrorDatos(
        'No puedes desactivar una categoría con productos activos.',
        codigo: 'CATEGORIA_CON_PRODUCTOS_ACTIVOS',
      );
    }
    if (texto.contains('MOVIMIENTO_INMUTABLE')) {
      return ErrorDatos(
        'Los movimientos de inventario son inmutables.',
        codigo: 'MOVIMIENTO_INMUTABLE',
      );
    }
    if (texto.contains('CODIGO_INMUTABLE')) {
      return ErrorDatos(
        'El código interno de un producto no se puede modificar.',
        codigo: 'CODIGO_INMUTABLE',
      );
    }
    if (texto.contains('STOCK_SIN_MOVIMIENTO')) {
      return ErrorDatos(
        'El stock solo puede cambiar mediante un movimiento registrado.',
        codigo: 'STOCK_SIN_MOVIMIENTO',
      );
    }
    if (texto.contains('FOREIGN KEY constraint failed')) {
      return ErrorDatos(
        'La operación referencia datos que no existen.',
        codigo: 'CLAVE_FORANEA',
      );
    }
    if (texto.contains('CHECK constraint failed')) {
      return ErrorDatos(
        'Los datos no cumplen una regla de integridad del inventario.',
        codigo: 'RESTRICCION',
      );
    }
    return ErrorDatos(
      'No se pudo completar la operación: $error',
      codigo: 'ERROR_ALMACENAMIENTO',
    );
  }

  Future<String> _siguienteCodigo(Transaction txn) async {
    final filas = await txn.rawQuery('''
SELECT COALESCE(MAX(CAST(SUBSTR(codigo_interno, 2) AS INTEGER)), 0) AS maximo
FROM productos
WHERE codigo_interno GLOB 'P[0-9]*'
''');
    final siguiente = _enteroDe(filas.first, 'maximo') + 1;
    return 'P${siguiente.toString().padLeft(6, '0')}';
  }

  String _nuevoId() {
    final tiempo = DateTime.now().microsecondsSinceEpoch.toRadixString(36);
    final azar = Random.secure().nextInt(0x7fffffff).toRadixString(36);
    return '${tiempo}_$azar';
  }

  String _ahora() => DateTime.now().toUtc().toIso8601String();

  String _validarNombreCategoria(String nombre) {
    final limpio = nombre.trim();
    if (limpio.isEmpty) {
      throw ErrorDatos('El nombre de la categoría es obligatorio.');
    }
    if (limpio.length > 120) {
      throw ErrorDatos('El nombre de la categoría no debe superar 120 caracteres.');
    }
    return limpio;
  }

  ({
    String nombre,
    String? marca,
    String? numeroParte,
    String? descripcion,
  }) _validarProducto({
    required String nombre,
    required int precioCentimos,
    required int? stockMinimo,
    String? marca,
    String? numeroParte,
    String? descripcion,
  }) {
    final nombreLimpio = nombre.trim();
    if (nombreLimpio.isEmpty) {
      throw ErrorDatos('El nombre del producto es obligatorio.');
    }
    if (nombreLimpio.length > 160) {
      throw ErrorDatos('El nombre del producto no debe superar 160 caracteres.');
    }
    if (precioCentimos <= 0) {
      throw ErrorDatos('El precio de venta debe ser mayor que cero.');
    }
    if (stockMinimo != null && stockMinimo < 0) {
      throw ErrorDatos('El stock mínimo no puede ser negativo.');
    }
    final marcaLimpia = _textoOpcional(marca);
    final parteLimpia = _textoOpcional(numeroParte);
    final descripcionLimpia = _textoOpcional(descripcion);
    if ((marcaLimpia?.length ?? 0) > 120) {
      throw ErrorDatos('La marca no debe superar 120 caracteres.');
    }
    if ((parteLimpia?.length ?? 0) > 120) {
      throw ErrorDatos('El número de parte no debe superar 120 caracteres.');
    }
    if ((descripcionLimpia?.length ?? 0) > 500) {
      throw ErrorDatos('La descripción no debe superar 500 caracteres.');
    }
    return (
      nombre: nombreLimpio,
      marca: marcaLimpia,
      numeroParte: parteLimpia,
      descripcion: descripcionLimpia,
    );
  }

  String? _textoOpcional(String? valor) {
    final limpio = valor?.trim();
    return limpio == null || limpio.isEmpty ? null : limpio;
  }

  int _enteroDe(Map<String, Object?> fila, String clave) {
    final valor = fila[clave];
    return valor is int ? valor : int.parse(valor.toString());
  }

  Categoria _categoriaDesde(Map<String, Object?> fila) => Categoria(
    id: fila['id']! as String,
    nombre: fila['nombre']! as String,
    descripcion: fila['descripcion'] as String?,
    activo: _enteroDe(fila, 'activo') == 1,
    productosActivos: _enteroDe(fila, 'productos_activos'),
    productosTotales: _enteroDe(fila, 'productos_totales'),
  );

  Producto _productoDesde(Map<String, Object?> fila) => Producto(
    id: fila['id']! as String,
    categoriaId: fila['categoria_id']! as String,
    categoriaNombre: fila['categoria_nombre']! as String,
    codigoInterno: fila['codigo_interno']! as String,
    nombre: fila['nombre']! as String,
    marca: fila['marca'] as String?,
    numeroParte: fila['numero_parte'] as String?,
    descripcion: fila['descripcion'] as String?,
    precioVentaCentimos: _enteroDe(fila, 'precio_venta_centimos'),
    stockActual: _enteroDe(fila, 'stock_actual'),
    stockMinimo: fila['stock_minimo'] == null
        ? null
        : _enteroDe(fila, 'stock_minimo'),
    activo: _enteroDe(fila, 'activo') == 1,
  );

  InventarioItem _inventarioDesde(Map<String, Object?> fila) => InventarioItem(
    productoId: fila['id']! as String,
    categoriaNombre: fila['categoria_nombre']! as String,
    codigoInterno: fila['codigo_interno']! as String,
    nombre: fila['nombre']! as String,
    precioVentaCentimos: _enteroDe(fila, 'precio_venta_centimos'),
    stockActual: _enteroDe(fila, 'stock_actual'),
    stockMinimo: fila['stock_minimo'] == null
        ? null
        : _enteroDe(fila, 'stock_minimo'),
    activo: _enteroDe(fila, 'activo') == 1,
  );

  KardexItem _kardexDesde(Map<String, Object?> fila) => KardexItem(
    movimientoId: fila['id']! as String,
    productoId: fila['producto_id']! as String,
    productoNombre: fila['producto_nombre']! as String,
    codigoInterno: fila['codigo_interno']! as String,
    tipo: fila['tipo']! as String,
    cantidad: _enteroDe(fila, 'cantidad'),
    stockAnterior: _enteroDe(fila, 'stock_anterior'),
    stockResultante: _enteroDe(fila, 'stock_resultante'),
    motivo: fila['motivo'] as String?,
    proveedor: fila['proveedor'] as String?,
    creadoEn: DateTime.parse(fila['creado_en']! as String),
  );
}
