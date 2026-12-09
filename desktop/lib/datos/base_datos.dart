import 'dart:io';

import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

/// Versión del esquema SQLite. Las migraciones viven en [_crearEsquema] y
/// [_actualizarEsquema].
const int versionEsquema = 1;

/// Nombre del archivo de la base de datos.
const String nombreArchivoBaseDatos = 'motostock.db';

/// Carpeta persistente de datos de la aplicación (nunca temporales ni junto al
/// ejecutable).
Future<Directory> carpetaDatos() async {
  final soporte = await getApplicationSupportDirectory();
  if (!await soporte.exists()) {
    await soporte.create(recursive: true);
  }
  return soporte;
}

/// Ruta completa del archivo de base de datos de la aplicación.
Future<String> rutaBaseDatosApp() async {
  final carpeta = await carpetaDatos();
  return p.join(carpeta.path, nombreArchivoBaseDatos);
}

/// Abre la base SQLite local con claves foráneas activadas y WAL.
///
/// [fabrica] permite usar la variante sin aislado en pruebas de widgets; la
/// aplicación usa siempre [databaseFactoryFfi].
Future<Database> abrirBaseDatos(
  String ruta, {
  DatabaseFactory? fabrica,
}) async {
  sqfliteFfiInit();
  final db = await (fabrica ?? databaseFactoryFfi).openDatabase(
    ruta,
    options: OpenDatabaseOptions(
      version: versionEsquema,
      onConfigure: (db) async {
        await db.execute('PRAGMA foreign_keys = ON');
      },
      onCreate: _crearEsquema,
      onUpgrade: _actualizarEsquema,
      onOpen: (db) async {
        await db.execute('PRAGMA journal_mode = WAL');
        await db.execute('PRAGMA synchronous = NORMAL');
        await db.execute('PRAGMA busy_timeout = 5000');
      },
    ),
  );
  final claves = await db.rawQuery('PRAGMA foreign_keys');
  final activas = claves.isNotEmpty && claves.first.values.first == 1;
  if (!activas) {
    await db.close();
    throw StateError('No se pudieron activar las claves foráneas de SQLite.');
  }
  return db;
}

Future<void> _crearEsquema(Database db, int version) async {
  await db.execute('''
CREATE TABLE categorias (
  id TEXT PRIMARY KEY NOT NULL,
  nombre TEXT NOT NULL COLLATE NOCASE UNIQUE,
  descripcion TEXT,
  activo INTEGER NOT NULL DEFAULT 1 CHECK (activo IN (0, 1)),
  creado_en TEXT NOT NULL,
  actualizado_en TEXT NOT NULL,
  CHECK (length(trim(nombre)) > 0)
)''');

  await db.execute('''
CREATE TABLE productos (
  id TEXT PRIMARY KEY NOT NULL,
  categoria_id TEXT NOT NULL,
  codigo_interno TEXT NOT NULL COLLATE NOCASE UNIQUE,
  nombre TEXT NOT NULL,
  marca TEXT,
  numero_parte TEXT,
  descripcion TEXT,
  precio_venta_centimos INTEGER NOT NULL
    CHECK (typeof(precio_venta_centimos) = 'integer' AND precio_venta_centimos > 0),
  stock_actual INTEGER NOT NULL DEFAULT 0
    CHECK (typeof(stock_actual) = 'integer' AND stock_actual >= 0),
  stock_minimo INTEGER
    CHECK (stock_minimo IS NULL OR
           (typeof(stock_minimo) = 'integer' AND stock_minimo >= 0)),
  activo INTEGER NOT NULL DEFAULT 1 CHECK (activo IN (0, 1)),
  creado_en TEXT NOT NULL,
  actualizado_en TEXT NOT NULL,
  CHECK (length(trim(nombre)) > 0),
  FOREIGN KEY (categoria_id) REFERENCES categorias(id)
    ON UPDATE RESTRICT ON DELETE RESTRICT
)''');

  await db.execute('''
CREATE TABLE movimientos (
  id TEXT PRIMARY KEY NOT NULL,
  producto_id TEXT NOT NULL,
  tipo TEXT NOT NULL
    CHECK (tipo IN ('STOCK_INICIAL', 'ENTRADA', 'SALIDA', 'AJUSTE')),
  cantidad INTEGER NOT NULL
    CHECK (typeof(cantidad) = 'integer' AND cantidad <> 0),
  stock_anterior INTEGER NOT NULL
    CHECK (typeof(stock_anterior) = 'integer' AND stock_anterior >= 0),
  stock_resultante INTEGER NOT NULL
    CHECK (typeof(stock_resultante) = 'integer' AND stock_resultante >= 0),
  motivo TEXT,
  proveedor TEXT,
  creado_en TEXT NOT NULL,
  CHECK (stock_resultante = stock_anterior + cantidad),
  CHECK (
    (tipo IN ('STOCK_INICIAL', 'ENTRADA') AND cantidad > 0) OR
    (tipo = 'SALIDA' AND cantidad < 0) OR
    (tipo = 'AJUSTE')
  ),
  CHECK (
    tipo IN ('STOCK_INICIAL', 'ENTRADA') OR
    (motivo IS NOT NULL AND length(trim(motivo)) > 0)
  ),
  FOREIGN KEY (producto_id) REFERENCES productos(id)
    ON UPDATE RESTRICT ON DELETE RESTRICT
)''');

  await db.execute('''
CREATE TABLE configuracion (
  clave TEXT PRIMARY KEY NOT NULL,
  valor TEXT NOT NULL
)''');

  await db.execute('''
CREATE INDEX idx_productos_categoria
  ON productos(categoria_id, activo)''');
  await db.execute('''
CREATE INDEX idx_productos_alerta
  ON productos(activo, stock_actual)''');
  await db.execute('''
CREATE INDEX idx_movimientos_producto
  ON movimientos(producto_id, creado_en DESC)''');
  await db.execute('''
CREATE INDEX idx_movimientos_fecha
  ON movimientos(creado_en DESC)''');

  // Los movimientos confirmados son inmutables.
  await db.execute('''
CREATE TRIGGER movimientos_no_actualizar
BEFORE UPDATE ON movimientos
BEGIN
  SELECT RAISE(ABORT, 'MOVIMIENTO_INMUTABLE');
END''');
  await db.execute('''
CREATE TRIGGER movimientos_no_borrar
BEFORE DELETE ON movimientos
BEGIN
  SELECT RAISE(ABORT, 'MOVIMIENTO_INMUTABLE');
END''');

  // El código interno es único e inmutable.
  await db.execute('''
CREATE TRIGGER productos_codigo_inmutable
BEFORE UPDATE OF codigo_interno ON productos
WHEN NEW.codigo_interno <> OLD.codigo_interno
BEGIN
  SELECT RAISE(ABORT, 'CODIGO_INMUTABLE');
END''');

  // El stock solo cambia junto con un movimiento que lo respalde.
  await db.execute('''
CREATE TRIGGER productos_stock_desde_movimiento
BEFORE UPDATE OF stock_actual ON productos
WHEN NEW.stock_actual <> OLD.stock_actual
BEGIN
  SELECT CASE WHEN NOT EXISTS (
    SELECT 1 FROM movimientos
    WHERE producto_id = OLD.id
      AND stock_anterior = OLD.stock_actual
      AND stock_resultante = NEW.stock_actual
  ) THEN RAISE(ABORT, 'STOCK_SIN_MOVIMIENTO') END;
END''');

  // No se desactiva una categoría que todavía tiene productos activos.
  await db.execute('''
CREATE TRIGGER categorias_con_productos_activos
BEFORE UPDATE OF activo ON categorias
WHEN OLD.activo = 1 AND NEW.activo = 0 AND EXISTS (
  SELECT 1 FROM productos WHERE categoria_id = OLD.id AND activo = 1
)
BEGIN
  SELECT RAISE(ABORT, 'CATEGORIA_CON_PRODUCTOS_ACTIVOS');
END''');

  final ahora = DateTime.now().toUtc().toIso8601String();
  await db.insert('configuracion', {
    'clave': 'nombre_negocio',
    'valor': 'MotoStock',
  });
  await db.insert('configuracion', {
    'clave': 'creado_en',
    'valor': ahora,
  });
}

Future<void> _actualizarEsquema(
  Database db,
  int versionAnterior,
  int versionNueva,
) async {
  // El esquema inicial es la versión 1. Las próximas migraciones se agregan
  // aquí de forma incremental, sin recrear tablas con datos.
}
