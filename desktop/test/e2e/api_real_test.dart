// Prueba contra la API real. Requiere un backend con base *_test:
//   MOTOSTOCK_E2E_URL=http://127.0.0.1:8011/api/v1 \
//   MOTOSTOCK_E2E_USUARIO=... MOTOSTOCK_E2E_PASSWORD=... flutter test test/e2e
// Sin esas variables se omite. Ver scripts/e2e_escritorio.sh.
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:motostock_desktop/api/api_client.dart';
import 'package:motostock_desktop/api/models.dart';
import 'package:motostock_desktop/api/servicio.dart';
import 'package:motostock_desktop/state/almacen.dart';
import 'package:motostock_desktop/state/diario_ventas.dart';

void main() {
  final url = Platform.environment['MOTOSTOCK_E2E_URL'];
  final usuario = Platform.environment['MOTOSTOCK_E2E_USUARIO'];
  final password = Platform.environment['MOTOSTOCK_E2E_PASSWORD'];
  final omitir = url == null || usuario == null || password == null
      ? 'Define MOTOSTOCK_E2E_URL, MOTOSTOCK_E2E_USUARIO y MOTOSTOCK_E2E_PASSWORD'
      : null;

  test('venta con reintento incierto descuenta stock una sola vez', () async {
    final temporal = await Directory.systemTemp.createTemp('motostock_e2e_');
    addTearDown(() => temporal.delete(recursive: true));
    final api = ApiClient(baseUrl: url!);
    final servicio = Servicio(api);
    final sesion = await servicio.iniciarSesion(
      usuario: usuario!,
      password: password!,
      nombreDispositivo: 'PC e2e',
    );
    expect(sesion.dispositivo.tipo, 'DESKTOP');

    // ADR-0006: el login no asigna autoridad; la PC la toma explícitamente.
    final inicial = await servicio.controlStatus();
    if (inicial.estado == 'UNASSIGNED') {
      api.controlVersion = (await servicio.activarControlInicial(
        versionControl: inicial.versionControl,
        cursorAplicado: inicial.ultimoCursor,
      )).versionControl;
    } else {
      api.controlVersion = inicial.versionControl;
    }
    final sufijo = DateTime.now().microsecondsSinceEpoch;
    final categoria = await servicio.crearCategoria('Frenos $sufijo');
    final producto = await servicio.crearProducto(
      categoriaId: categoria.id,
      nombre: 'Pastilla de freno $sufijo',
      precioCentimos: 3550,
      stockInicial: 5,
      stockMinimo: 2,
    );
    final control = await servicio.controlStatus();
    expect(control.estado, 'DESKTOP_ACTIVE');
    expect(control.dispositivoAutorizadoId, sesion.dispositivo.id);
    api.controlVersion = control.versionControl;

    // Primer envío: el servidor confirma pero el cliente "no se entera".
    var intentos = 0;
    final diario = DiarioVentas(
      almacen: Almacen(
        nombreArchivo: 'venta_pendiente.json',
        directorio: () async => temporal,
      ),
      enviar: (pendiente) async {
        intentos++;
        final respuesta = await servicio.enviarVenta(pendiente);
        if (intentos == 1) throw const SocketException('respuesta perdida');
        return respuesta;
      },
    );
    final cuerpo = Servicio.cuerpoVenta(
      lineas: [
        LineaVenta(
          productoId: producto.id,
          nombre: producto.nombre,
          codigo: producto.codigoInterno,
          cantidad: 2,
          precioUnitarioCentimos: 3550,
          versionProducto: producto.version,
        ),
      ],
      descuentoCentimos: 100,
      pagos: [
        {
          'metodo': 'EFECTIVO',
          'importe_centimos': 7000,
          'recibido_centimos': 10000,
        },
      ],
    );

    final incierta = await diario.confirmar(
      cuerpo: cuerpo,
      versionControl: api.controlVersion,
    );
    expect(incierta, isA<VentaIncierta>());

    final verificada = await diario.verificar();
    expect(verificada, isA<VentaConfirmada>());
    final venta = (verificada as VentaConfirmada).venta;
    expect(venta.id, (incierta as VentaIncierta).pendiente.ventaId);
    expect(venta.totalCentimos, 7000);
    expect(venta.descuentoCentimos, 100);
    expect(venta.pagos.single.vueltoCentimos, 3000);

    final inventario = await servicio.inventario(
      buscar: 'Pastilla de freno $sufijo',
    );
    expect(inventario.single.stockActual, 3, reason: 'una sola venta aplicada');

    final kardex = await servicio.kardex(producto.id);
    expect(
      kardex.map((k) => k.tipoOperacion),
      containsAll(['STOCK_INICIAL', 'VENTA']),
    );
    expect(kardex.where((k) => k.tipoOperacion == 'VENTA'), hasLength(1));

    // Movimientos manuales desde la pantalla de inventario.
    await servicio.registrarEntrada(productoId: producto.id, cantidad: 4);
    final trasEntrada = (await servicio.inventario(
      buscar: 'Pastilla de freno $sufijo',
    )).single;
    expect(trasEntrada.stockActual, 7);
    await servicio.registrarAjuste(
      productoId: producto.id,
      delta: -1,
      versionStock: trasEntrada.versionStock,
      motivo: 'Conteo físico e2e',
    );
    final trasAjuste = (await servicio.inventario(
      buscar: 'Pastilla de freno $sufijo',
    )).single;
    expect(trasAjuste.stockActual, 6);
  }, skip: omitir);
}
