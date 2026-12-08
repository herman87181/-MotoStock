/// Importe de una devolución con la fórmula de piso acumulado (docs/02).
///
/// importe = ⌊total_linea × (devueltas_antes + cantidad) / cantidad_vendida⌋
///           − importe_antes
///
/// Así la suma de devoluciones parciales nunca supera el total de la línea y la
/// última unidad recoge el resto. Equivale a `importe_devolucion` del backend
/// (vectores en `contracts/vectores_compartidos.json`). Solo enteros.
int importeDevolucion({
  required int totalLinea,
  required int cantidadVendida,
  required int devueltasAntes,
  required int importeAntes,
  required int cantidad,
}) {
  if (cantidadVendida <= 0 || cantidad <= 0) {
    throw ArgumentError('Cantidades inválidas.');
  }
  if (devueltasAntes + cantidad > cantidadVendida) {
    throw ArgumentError('La devolución supera la cantidad pendiente.');
  }
  final acumulado = totalLinea * (devueltasAntes + cantidad) ~/ cantidadVendida;
  return acumulado - importeAntes;
}

/// Lo ya devuelto de una línea de venta.
class DevueltoLinea {
  const DevueltoLinea({this.cantidad = 0, this.importeCentimos = 0});

  final int cantidad;
  final int importeCentimos;

  DevueltoLinea sumar(int cantidad, int importe) => DevueltoLinea(
    cantidad: this.cantidad + cantidad,
    importeCentimos: importeCentimos + importe,
  );
}

/// Cantidades a devolver de una línea: aptas (reingresan a stock) y dañadas.
class CantidadesDevolucion {
  const CantidadesDevolucion({this.aptas = 0, this.danadas = 0});

  final int aptas;
  final int danadas;
}

/// Línea de venta mínima para calcular devoluciones.
class LineaDevolvible {
  const LineaDevolvible({
    required this.detalleVentaId,
    required this.cantidad,
    required this.totalCentimos,
  });

  final String detalleVentaId;
  final int cantidad;
  final int totalCentimos;
}

/// Detalles y su importe total, en el mismo orden en que los procesa el servidor
/// (aptas antes que dañadas, el acumulado avanza dentro de la devolución).
({List<Map<String, dynamic>> detalles, int importeCentimos})
calcularDevolucion({
  required List<LineaDevolvible> lineas,
  required Map<String, DevueltoLinea> previas,
  required Map<String, CantidadesDevolucion> cantidades,
}) {
  final detalles = <Map<String, dynamic>>[];
  var total = 0;
  for (final linea in lineas) {
    final pedido = cantidades[linea.detalleVentaId];
    if (pedido == null) continue;
    var acumulado = previas[linea.detalleVentaId] ?? const DevueltoLinea();
    for (final (cantidad, reingresa) in [
      (pedido.aptas, true),
      (pedido.danadas, false),
    ]) {
      if (cantidad <= 0) continue;
      final importe = importeDevolucion(
        totalLinea: linea.totalCentimos,
        cantidadVendida: linea.cantidad,
        devueltasAntes: acumulado.cantidad,
        importeAntes: acumulado.importeCentimos,
        cantidad: cantidad,
      );
      acumulado = acumulado.sumar(cantidad, importe);
      total += importe;
      detalles.add({
        'detalle_venta_id': linea.detalleVentaId,
        'cantidad': cantidad,
        'reingresa_stock': reingresa,
      });
    }
  }
  return (detalles: detalles, importeCentimos: total);
}

/// Lo devuelto por línea a partir de las devoluciones registradas.
Map<String, DevueltoLinea> devueltoPorLinea(
  Iterable<({String detalleVentaId, int cantidad, int importeCentimos})>
  detalles,
) {
  final resultado = <String, DevueltoLinea>{};
  for (final detalle in detalles) {
    resultado[detalle.detalleVentaId] =
        (resultado[detalle.detalleVentaId] ?? const DevueltoLinea()).sumar(
          detalle.cantidad,
          detalle.importeCentimos,
        );
  }
  return resultado;
}
