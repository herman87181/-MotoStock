import '../api/api_client.dart';
import '../api/api_exception.dart';
import '../api/models.dart';
import 'almacen.dart';

/// Venta enviada (o por enviar) cuyo resultado aún no se conoce.
///
/// Guarda exactamente lo que se envía: la clave de idempotencia, la versión de
/// control y el cuerpo con el ID de venta. Reenviarla no crea otra venta.
class VentaPendiente {
  const VentaPendiente({
    required this.clave,
    required this.versionControl,
    required this.cuerpo,
    required this.creadaEn,
    this.generacion,
  });

  final String clave;
  final int versionControl;

  /// Generación del servidor con la que se selló (ADR-0004). Nula en diarios
  /// escritos antes de este campo: se usa la vigente del cliente.
  final String? generacion;
  final Map<String, dynamic> cuerpo;
  final DateTime creadaEn;

  String get ventaId => cuerpo['id'].toString();

  Map<String, dynamic> aJson() => {
    'clave': clave,
    'version_control': versionControl,
    if (generacion != null) 'generacion_servidor': generacion,
    'cuerpo': cuerpo,
    'creada_en': creadaEn.toUtc().toIso8601String(),
  };

  static VentaPendiente? desde(Map<String, dynamic>? json) {
    if (json == null) return null;
    final cuerpo = json['cuerpo'];
    final clave = json['clave'];
    final version = json['version_control'];
    if (cuerpo is! Map || clave is! String || version is! int) return null;
    return VentaPendiente(
      clave: clave,
      versionControl: version,
      generacion: json['generacion_servidor']?.toString(),
      cuerpo: cuerpo.cast<String, dynamic>(),
      creadaEn:
          DateTime.tryParse(json['creada_en']?.toString() ?? '') ??
          DateTime.now().toUtc(),
    );
  }
}

sealed class ResultadoVenta {
  const ResultadoVenta();
}

class VentaConfirmada extends ResultadoVenta {
  const VentaConfirmada(this.venta);
  final Venta venta;
}

/// El servidor respondió y no aplicó la venta. El carrito puede corregirse.
class VentaRechazada extends ResultadoVenta {
  const VentaRechazada(this.error);
  final ApiException error;
}

/// No se sabe si el servidor confirmó. Hay que verificar con el mismo ID.
class VentaIncierta extends ResultadoVenta {
  const VentaIncierta(this.pendiente, this.motivo);
  final VentaPendiente pendiente;
  final String motivo;
}

/// Diario de confirmación de ventas de la PC (siempre online).
///
/// 1. Persiste la venta antes de enviarla.
/// 2. Si el servidor confirma o rechaza, cierra el diario.
/// 3. Si la respuesta es incierta, la conserva y bloquea ventas nuevas hasta
///    verificarla reenviando la misma operación o descartarla explícitamente.
class DiarioVentas {
  DiarioVentas({required this.almacen, required this.enviar});

  final Almacen almacen;
  final Future<dynamic> Function(VentaPendiente pendiente) enviar;

  Future<VentaPendiente?> pendiente() async =>
      VentaPendiente.desde(await almacen.leer());

  /// Registra una venta nueva y la envía. Falla si ya hay una pendiente.
  Future<ResultadoVenta> confirmar({
    required Map<String, dynamic> cuerpo,
    required int versionControl,
    String? generacion,
  }) async {
    final previa = await pendiente();
    if (previa != null) {
      return VentaIncierta(
        previa,
        'Hay una venta anterior sin verificar. Verifícala antes de vender.',
      );
    }
    final nueva = VentaPendiente(
      clave: nuevoUuid(),
      versionControl: versionControl,
      generacion: generacion,
      cuerpo: {...cuerpo, 'id': cuerpo['id'] ?? nuevoUuid()},
      creadaEn: DateTime.now().toUtc(),
    );
    // Si no se puede persistir, no se envía: así nunca hay una venta sin rastro.
    await almacen.escribirEstricto(nueva.aJson());
    return _enviar(nueva);
  }

  /// Reenvía la venta pendiente con la misma clave, cuerpo y versión.
  Future<ResultadoVenta?> verificar() async {
    final actual = await pendiente();
    if (actual == null) return null;
    return _enviar(actual);
  }

  /// Descarta el registro local. No anula nada en el servidor.
  Future<void> descartar() => almacen.borrar();

  Future<ResultadoVenta> _enviar(VentaPendiente pendiente) async {
    try {
      final respuesta = await enviar(pendiente);
      final venta = Venta.desde(respuesta);
      await almacen.borrar();
      return VentaConfirmada(venta);
    } on ApiException catch (error) {
      if (error.esRechazoDefinitivo) {
        await almacen.borrar();
        return VentaRechazada(error);
      }
      return VentaIncierta(pendiente, error.mensaje);
    } catch (error) {
      return VentaIncierta(pendiente, 'Sin respuesta del servidor: $error');
    }
  }
}
