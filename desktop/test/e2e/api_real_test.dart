// Prueba contra la API real. Requiere un backend con base *_test:
//   MOTOSTOCK_E2E_URL=http://127.0.0.1:8011/api/v1 \
//   MOTOSTOCK_E2E_USUARIO=... MOTOSTOCK_E2E_PASSWORD=... flutter test test/e2e
// Sin esas variables se omite. Ver scripts/e2e_escritorio.sh.
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:motostock_desktop/api/api_client.dart';
import 'package:motostock_desktop/api/api_exception.dart';
import 'package:motostock_desktop/api/models.dart';
import 'package:motostock_desktop/api/servicio.dart';
import 'package:motostock_desktop/api/tiempo_real.dart';
import 'package:motostock_desktop/state/almacen.dart';
import 'package:motostock_desktop/state/diario_ventas.dart';
import 'package:motostock_desktop/state/lector_remoto.dart';
import 'package:motostock_desktop/utils/devoluciones.dart';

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

    // Entrada con varios productos en una operación.
    final segundo = await servicio.crearProducto(
      categoriaId: categoria.id,
      nombre: 'Disco de freno $sufijo',
      precioCentimos: 9000,
      stockInicial: 1,
    );
    await servicio.registrarEntradaVarios(
      lineas: [
        (productoId: producto.id, cantidad: 2),
        (productoId: segundo.id, cantidad: 3),
      ],
      proveedor: 'Proveedor e2e',
    );
    expect((await servicio.producto(producto.id)).stockActual, 8);
    expect((await servicio.producto(segundo.id)).stockActual, 4);

    // Devolución parcial: 1 apta (vuelve a stock) y el reembolso exacto que
    // calcula el cliente con la fórmula compartida.
    final detalle = venta.detalles.single;
    final calculo = calcularDevolucion(
      lineas: [
        LineaDevolvible(
          detalleVentaId: detalle.id,
          cantidad: detalle.cantidad,
          totalCentimos: detalle.totalCentimos,
        ),
      ],
      previas: const {},
      cantidades: {detalle.id: const CantidadesDevolucion(aptas: 1)},
    );
    final devolucion = await servicio.registrarDevolucion(
      ventaId: venta.id,
      motivo: 'Cliente devolvió una pastilla',
      detalles: calculo.detalles,
      reembolsos: [
        {'metodo': 'EFECTIVO', 'importe_centimos': calculo.importeCentimos},
      ],
    );
    expect(devolucion.importeTotalCentimos, calculo.importeCentimos);
    expect((await servicio.venta(venta.id)).estado, 'DEVUELTA_PARCIAL');
    expect((await servicio.producto(producto.id)).stockActual, 9);
    expect(await servicio.devoluciones(venta.id), hasLength(1));

    // Conteo parcial: se cuenta 7 donde se esperaban 9 → ajuste de -2.
    var conteo = await servicio.iniciarConteo(
      tipo: 'PARCIAL',
      productoIds: [producto.id],
    );
    expect(conteo.abierto, isTrue);
    conteo = await servicio.guardarConteo(
      conteo: conteo,
      cantidades: {producto.id: 7},
    );
    expect(conteo.detalles.single.diferencia, -2);
    conteo = await servicio.confirmarConteo(
      conteo: conteo,
      motivo: 'Conteo e2e',
      aceptarNoContados: false,
    );
    expect(conteo.estado, 'CONFIRMADO');
    expect((await servicio.producto(producto.id)).stockActual, 7);

    // La auditoría registra lo anterior.
    final actividad = await servicio.auditoria(entidad: 'conteo');
    expect(actividad.items.map((e) => e.accion), contains('CONFIRMAR_CONTEO'));
  }, skip: omitir);

  test('lector remoto real: PC y móvil por WebSocket', () async {
    final api = ApiClient(baseUrl: url!);
    final servicio = Servicio(api);
    Sesion pc;
    try {
      pc = await servicio.iniciarSesion(
        usuario: usuario!,
        password: password!,
        nombreDispositivo: 'PC e2e',
      );
    } on ApiException catch (error) {
      pc = await servicio.iniciarSesion(
        usuario: usuario!,
        password: password!,
        nombreDispositivo: 'PC e2e',
        dispositivoId: error.detalles['dispositivo_id']?.toString(),
      );
    }
    expect(pc.control.estado, 'DESKTOP_ACTIVE');

    // Móvil: login, vínculo por QR y conexión WebSocket propia.
    final http = HttpClient();
    addTearDown(http.close);
    Future<Map<String, dynamic>> post(
      String ruta,
      Object cuerpo, {
      String? token,
    }) async {
      final peticion = await http.postUrl(Uri.parse('$url$ruta'));
      peticion.headers.contentType = ContentType.json;
      if (token != null) peticion.headers.set('Authorization', 'Bearer $token');
      peticion.write(jsonEncode(cuerpo));
      final respuesta = await peticion.close();
      final texto = await respuesta.transform(utf8.decoder).join();
      expect(respuesta.statusCode, lessThan(300), reason: texto);
      return jsonDecode(texto) as Map<String, dynamic>;
    }

    final movil = await post('/auth/login', {
      'nombre_usuario': usuario,
      'password': password,
      'dispositivo': {'tipo': 'MOBILE', 'nombre': 'Móvil e2e'},
    });
    final tokenMovil = movil['access_token'] as String;
    final qr = await servicio.crearTokenVinculacion();
    await post('/dispositivos/vinculaciones/confirmar', {
      'token': qr.token,
    }, token: tokenMovil);

    final canal = TiempoReal(
      baseUrl: () => url,
      token: () => api.accessToken,
      renovarToken: api.renovarSesion,
    );
    final leidos = <String>[];
    final lector = LectorRemoto(
      canal: canal,
      resolver: (codigo, formato) async {
        leidos.add(codigo);
        return const ResultadoLectura('ACEPTADO', productoId: null);
      },
    );
    addTearDown(() async {
      await lector.cerrar();
      await canal.cerrar();
    });
    canal.iniciar();
    await canal.cambiosConexion.firstWhere((c) => c);

    final socketMovil = await WebSocket.connect(
      TiempoReal.urlWebSocket(url),
      headers: {'Authorization': 'Bearer $tokenMovil'},
    );
    addTearDown(() => socketMovil.close(1000));
    final mensajes = socketMovil
        .map((m) => jsonDecode(m as String) as Map<String, dynamic>)
        .asBroadcastStream();
    Future<Map<String, dynamic>> esperar(String evento) => mensajes
        .firstWhere((m) => m['evento'] == evento)
        .timeout(const Duration(seconds: 10));
    void enviar(
      String evento,
      Map<String, dynamic> datos,
      String? sesion, [
      String? id,
    ]) {
      socketMovil.add(
        jsonEncode({
          'version': 1,
          'evento': evento,
          'id_evento': id ?? nuevoUuid(),
          'sesion_id': ?sesion,
          'datos': datos,
        }),
      );
    }

    // El servidor registra la conexión antes de responder el primer ping.
    final pong = esperar('pong');
    enviar('ping', const {}, null);
    await pong;

    final solicitud = esperar('scanner.start');
    expect(lector.iniciar(nuevoCarrito()), isTrue);
    final sesionId = (await solicitud)['sesion_id'] as String;
    Future<void> hasta(bool Function() condicion) async {
      if (condicion()) return;
      await lector.cambios
          .firstWhere((_) => condicion())
          .timeout(const Duration(seconds: 10));
    }

    await hasta(() => lector.sesionId == sesionId);

    enviar('scanner.ready', {'camara_permitida': true}, sesionId);
    await hasta(() => lector.estado == EstadoLector.activo);

    final lectura = nuevoUuid();
    final ack = esperar('scanner.ack');
    enviar(
      'scanner.barcode',
      {'codigo': 'E2E-1', 'formato': 'CODE_128'},
      sesionId,
      lectura,
    );
    expect((await ack)['datos']['resultado'], 'ACEPTADO');

    // ACK perdido: el mismo ID devuelve el ACK guardado, sin otra lectura.
    final repetido = esperar('scanner.ack');
    enviar(
      'scanner.barcode',
      {'codigo': 'E2E-1', 'formato': 'CODE_128'},
      sesionId,
      lectura,
    );
    expect((await repetido)['datos']['id_evento_escaneo'], lectura);
    expect(leidos, ['E2E-1']);

    // Notificación post-commit al móvil cuando la PC crea un producto.
    final aviso = esperar('products.updated');
    final categoria = await servicio.crearCategoria(
      'WS ${DateTime.now().microsecondsSinceEpoch}',
    );
    final producto = await servicio.crearProducto(
      categoriaId: categoria.id,
      nombre: 'Producto WS',
      precioCentimos: 100,
      stockInicial: 1,
    );
    expect((await aviso)['datos']['producto_ids'], contains(producto.id));

    final parada = esperar('scanner.stopped');
    lector.detener('VENTA_CONFIRMADA');
    expect((await parada)['datos']['motivo'], 'VENTA_CONFIRMADA');
  }, skip: omitir);
}
