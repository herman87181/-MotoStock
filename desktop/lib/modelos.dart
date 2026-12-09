/// Modelos de MotoStock Lite. Todo importe se maneja en céntimos enteros.
library;

/// Formatea céntimos como soles peruanos sin usar punto flotante.
String soles(int centimos) {
  final negativo = centimos < 0;
  final absoluto = centimos.abs();
  final entero = absoluto ~/ 100;
  final decimales = absoluto % 100;
  final agrupado = entero.toString().replaceAllMapped(
    RegExp(r'\B(?=(\d{3})+(?!\d))'),
    (_) => ',',
  );
  final signo = negativo ? '-' : '';
  return '${signo}S/ $agrupado.${decimales.toString().padLeft(2, '0')}';
}

/// Texto editable sin símbolo para un importe en céntimos.
String solesEditable(int centimos) {
  final entero = centimos ~/ 100;
  final decimales = centimos % 100;
  return '$entero.${decimales.toString().padLeft(2, '0')}';
}

/// Convierte texto de soles a céntimos enteros sin coma flotante.
int? centimosDesdeTexto(String texto) {
  final limpio = texto.trim().replaceAll(' ', '').replaceAll(',', '.');
  if (limpio.isEmpty) return null;
  final partes = limpio.split('.');
  if (partes.length > 2) return null;
  final enteroTexto = partes[0].isEmpty ? '0' : partes[0];
  final decimalTexto = partes.length == 2 ? partes[1] : '';
  if (!RegExp(r'^\d+$').hasMatch(enteroTexto)) return null;
  if (decimalTexto.length > 2) return null;
  if (decimalTexto.isNotEmpty && !RegExp(r'^\d+$').hasMatch(decimalTexto)) {
    return null;
  }
  final entero = int.tryParse(enteroTexto);
  if (entero == null) return null;
  final decimales = int.parse(decimalTexto.padRight(2, '0'));
  return entero * 100 + decimales;
}

class Categoria {
  Categoria({
    required this.id,
    required this.nombre,
    required this.descripcion,
    required this.activo,
    this.productosActivos = 0,
    this.productosTotales = 0,
  });

  final String id;
  final String nombre;
  final String? descripcion;
  final bool activo;
  final int productosActivos;
  final int productosTotales;
}

class Producto {
  Producto({
    required this.id,
    required this.categoriaId,
    required this.categoriaNombre,
    required this.codigoInterno,
    required this.nombre,
    required this.marca,
    required this.numeroParte,
    required this.descripcion,
    required this.precioVentaCentimos,
    required this.stockActual,
    required this.stockMinimo,
    required this.activo,
  });

  final String id;
  final String categoriaId;
  final String categoriaNombre;
  final String codigoInterno;
  final String nombre;
  final String? marca;
  final String? numeroParte;
  final String? descripcion;
  final int precioVentaCentimos;
  final int stockActual;
  final int? stockMinimo;
  final bool activo;

  bool get stockBajo =>
      stockActual == 0 ||
      (stockMinimo != null && stockActual <= stockMinimo!);
}

class InventarioItem {
  InventarioItem({
    required this.productoId,
    required this.categoriaNombre,
    required this.codigoInterno,
    required this.nombre,
    required this.precioVentaCentimos,
    required this.stockActual,
    required this.stockMinimo,
    required this.activo,
  });

  final String productoId;
  final String categoriaNombre;
  final String codigoInterno;
  final String nombre;
  final int precioVentaCentimos;
  final int stockActual;
  final int? stockMinimo;
  final bool activo;

  bool get agotado => stockActual == 0;

  bool get stockBajo =>
      agotado || (stockMinimo != null && stockActual <= stockMinimo!);
}

class KardexItem {
  KardexItem({
    required this.movimientoId,
    required this.productoId,
    required this.productoNombre,
    required this.codigoInterno,
    required this.tipo,
    required this.cantidad,
    required this.stockAnterior,
    required this.stockResultante,
    required this.motivo,
    required this.proveedor,
    required this.creadoEn,
  });

  final String movimientoId;
  final String productoId;
  final String productoNombre;
  final String codigoInterno;
  final String tipo;
  final int cantidad;
  final int stockAnterior;
  final int stockResultante;
  final String? motivo;
  final String? proveedor;
  final DateTime creadoEn;
}

class ResumenInventario {
  const ResumenInventario({
    required this.productosActivos,
    required this.productosTotales,
    required this.categoriasActivas,
    required this.unidadesTotales,
    required this.valorCentimos,
    required this.stockBajo,
    required this.agotados,
  });

  final int productosActivos;
  final int productosTotales;
  final int categoriasActivas;
  final int unidadesTotales;
  final int valorCentimos;
  final int stockBajo;
  final int agotados;
}

class Configuracion {
  const Configuracion({
    required this.nombreNegocio,
    required this.rutaBaseDatos,
  });

  final String nombreNegocio;
  final String rutaBaseDatos;
}

/// Etiqueta legible para un tipo de movimiento.
String etiquetaMovimiento(String tipo) {
  switch (tipo) {
    case 'STOCK_INICIAL':
      return 'Stock inicial';
    case 'ENTRADA':
      return 'Entrada';
    case 'SALIDA':
      return 'Salida';
    case 'AJUSTE':
      return 'Ajuste';
    default:
      return tipo;
  }
}
