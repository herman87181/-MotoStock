import 'package:material_ui/material_ui.dart';

import '../state/app_state.dart';
import '../theme.dart';
import '../widgets/comunes.dart';
import 'actividad_screen.dart';
import 'catalogo_screen.dart';
import 'configuracion_screen.dart';
import 'control_screen.dart';
import 'inicio_screen.dart';
import 'inventario_screen.dart';
import 'pos_screen.dart';
import 'ventas_screen.dart';

class SeccionApp {
  const SeccionApp(this.titulo, this.icono, this.iconoActivo);

  final String titulo;
  final IconData icono;
  final IconData iconoActivo;
}

const secciones = <SeccionApp>[
  SeccionApp('Inicio', Icons.home_outlined, Icons.home),
  SeccionApp('Venta', Icons.point_of_sale_outlined, Icons.point_of_sale),
  SeccionApp('Catálogo', Icons.inventory_2_outlined, Icons.inventory_2),
  SeccionApp('Ventas', Icons.receipt_long_outlined, Icons.receipt_long),
  SeccionApp('Inventario', Icons.warehouse_outlined, Icons.warehouse),
  SeccionApp('Actividad', Icons.history_outlined, Icons.history),
  SeccionApp('Control', Icons.devices_outlined, Icons.devices),
  SeccionApp('Configuración', Icons.settings_outlined, Icons.settings),
];

class PantallaPrincipal extends StatefulWidget {
  const PantallaPrincipal({super.key, required this.state});

  final AppState state;

  @override
  State<PantallaPrincipal> createState() => _PantallaPrincipalState();
}

class _PantallaPrincipalState extends State<PantallaPrincipal> {
  int _indice = 0;
  String? _ultimoAviso;
  String? _ultimoError;

  AppState get estado => widget.state;

  @override
  void initState() {
    super.initState();
    estado.addListener(_reaccionar);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      estado.refrescarControl();
    });
  }

  @override
  void dispose() {
    estado.removeListener(_reaccionar);
    super.dispose();
  }

  void _reaccionar() {
    final aviso = estado.aviso;
    final error = estado.error;
    if (aviso != null && aviso != _ultimoAviso) {
      _ultimoAviso = aviso;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        mostrarSnack(context, aviso);
        estado.limpiarMensajes();
      });
    } else if (aviso == null) {
      _ultimoAviso = null;
    }
    if (error != null && error != _ultimoError) {
      _ultimoError = error;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        mostrarSnack(context, error, error: true);
        estado.limpiarMensajes();
      });
    } else if (error == null) {
      _ultimoError = null;
    }
  }

  void _seleccionar(int indice) => setState(() => _indice = indice);

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: LayoutBuilder(
        builder: (context, restricciones) {
          final compacto = restricciones.maxWidth < 900;
          return Row(
            children: [
              if (!compacto)
                _BarraLateral(
                  indice: _indice,
                  alSeleccionar: _seleccionar,
                  estado: estado,
                ),
              Expanded(
                child: Column(
                  children: [
                    _Encabezado(
                      estado: estado,
                      compacto: compacto,
                      alSalir: () => estado.cerrarSesion(),
                      alSalirLocal: () => estado.cerrarSesion(soloLocal: true),
                      alRefrescar: () async {
                        await estado.refrescarControl();
                        await estado.refrescarConfiguracion();
                        if (!context.mounted) return;
                        mostrarSnack(context, 'Estado actualizado.');
                      },
                    ),
                    Expanded(
                      child: IndexedStack(
                        index: _indice,
                        children: [
                          PantallaInicio(
                            state: estado,
                            alNavegar: _seleccionar,
                          ),
                          PantallaPos(state: estado),
                          PantallaCatalogo(state: estado),
                          PantallaVentas(state: estado),
                          PantallaInventario(state: estado),
                          PantallaActividad(state: estado),
                          PantallaControl(state: estado),
                          PantallaConfiguracion(state: estado),
                        ],
                      ),
                    ),
                    if (compacto)
                      NavigationBar(
                        selectedIndex: _indice,
                        onDestinationSelected: _seleccionar,
                        labelBehavior:
                            NavigationDestinationLabelBehavior.onlyShowSelected,
                        destinations: secciones
                            .map(
                              (seccion) => NavigationDestination(
                                icon: Icon(seccion.icono),
                                selectedIcon: Icon(seccion.iconoActivo),
                                label: seccion.titulo,
                              ),
                            )
                            .toList(),
                      ),
                  ],
                ),
              ),
            ],
          );
        },
      ),
    );
  }
}

class _BarraLateral extends StatelessWidget {
  const _BarraLateral({
    required this.indice,
    required this.alSeleccionar,
    required this.estado,
  });

  final int indice;
  final void Function(int) alSeleccionar;
  final AppState estado;

  @override
  Widget build(BuildContext context) {
    return Container(
      width: 232,
      color: const Color(0xFF0F2E1B),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 24, 20, 18),
            child: Row(
              children: [
                const Icon(Icons.two_wheeler, color: Colors.white, size: 26),
                const SizedBox(width: 10),
                Text(
                  'MotoStock',
                  style: Theme.of(context).textTheme.titleLarge?.copyWith(
                    color: Colors.white,
                    fontWeight: FontWeight.w800,
                  ),
                ),
              ],
            ),
          ),
          const _Linea(),
          const SizedBox(height: 10),
          Expanded(
            child: ListView.builder(
              padding: const EdgeInsets.symmetric(horizontal: 10),
              itemCount: secciones.length,
              itemBuilder: (context, posicion) {
                final seccion = secciones[posicion];
                final activo = posicion == indice;
                return Padding(
                  padding: const EdgeInsets.only(bottom: 4),
                  child: Material(
                    color: activo
                        ? Colors.white.withValues(alpha: 0.14)
                        : Colors.transparent,
                    borderRadius: BorderRadius.circular(10),
                    child: InkWell(
                      borderRadius: BorderRadius.circular(10),
                      onTap: () => alSeleccionar(posicion),
                      child: Padding(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 14,
                          vertical: 12,
                        ),
                        child: Row(
                          children: [
                            Icon(
                              activo ? seccion.iconoActivo : seccion.icono,
                              color: activo
                                  ? Colors.white
                                  : Colors.white.withValues(alpha: 0.7),
                              size: 20,
                            ),
                            const SizedBox(width: 12),
                            Text(
                              seccion.titulo,
                              style: TextStyle(
                                color: activo
                                    ? Colors.white
                                    : Colors.white.withValues(alpha: 0.78),
                                fontWeight: activo
                                    ? FontWeight.w700
                                    : FontWeight.w500,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                );
              },
            ),
          ),
          const _Linea(),
          Padding(
            padding: const EdgeInsets.all(16),
            child: _Autoridad(estado: estado),
          ),
        ],
      ),
    );
  }
}

class _Autoridad extends StatelessWidget {
  const _Autoridad({required this.estado});

  final AppState estado;

  @override
  Widget build(BuildContext context) {
    final tiene = estado.tieneAutoridad;
    return Container(
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: Colors.white.withValues(alpha: 0.08),
        borderRadius: BorderRadius.circular(10),
      ),
      child: Row(
        children: [
          Icon(
            tiene ? Icons.verified_user : Icons.gpp_maybe_outlined,
            color: tiene ? const Color(0xFF8DE0A4) : const Color(0xFFFFD27A),
            size: 20,
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  tiene ? 'Autoridad comercial' : 'Sin autoridad',
                  style: TextStyle(
                    color: Colors.white.withValues(alpha: 0.95),
                    fontSize: 12,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                Text(
                  etiquetaControl(estado.estadoControl),
                  style: TextStyle(
                    color: Colors.white.withValues(alpha: 0.65),
                    fontSize: 11,
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _Linea extends StatelessWidget {
  const _Linea();

  @override
  Widget build(BuildContext context) {
    return Divider(color: Colors.white.withValues(alpha: 0.12), height: 1);
  }
}

class _Encabezado extends StatelessWidget {
  const _Encabezado({
    required this.estado,
    required this.compacto,
    required this.alSalir,
    required this.alSalirLocal,
    required this.alRefrescar,
  });

  final AppState estado;
  final bool compacto;
  final VoidCallback alSalir;
  final VoidCallback alSalirLocal;
  final Future<void> Function() alRefrescar;

  @override
  Widget build(BuildContext context) {
    final sesion = estado.sesion;
    final control = sesion?.control;
    final tiene = estado.tieneAutoridad;
    return Container(
      height: 64,
      padding: const EdgeInsets.symmetric(horizontal: 20),
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(bottom: BorderSide(color: bordeSuave)),
      ),
      child: Row(
        children: [
          if (compacto)
            const Padding(
              padding: EdgeInsets.only(right: 10),
              child: Icon(Icons.two_wheeler, color: verdeMotoStock),
            ),
          Expanded(
            child: Text(
              estado.configuracion?.nombreNegocio ?? 'MotoStock',
              style: Theme.of(context).textTheme.titleMedium
                  ?.copyWith(fontWeight: FontWeight.w700),
              overflow: TextOverflow.ellipsis,
            ),
          ),
          if (!compacto && control != null) ...[
            EtiquetaEstado(
              texto: etiquetaControl(control.estado),
              color: tiene ? verdeMotoStock : const Color(0xFF9A6A00),
            ),
            const SizedBox(width: 10),
            EtiquetaEstado(
              texto: 'v${control.versionControl}',
              color: textoSuave,
            ),
            const SizedBox(width: 14),
          ],
          IconButton(
            tooltip: 'Actualizar estado',
            onPressed: () => alRefrescar(),
            icon: const Icon(Icons.refresh),
          ),
          PopupMenuButton<String>(
            tooltip: 'Sesión de ${sesion?.usuario.nombreUsuario ?? ''}',
            icon: const Icon(Icons.account_circle_outlined),
            onSelected: (valor) {
              if (valor == 'salir') alSalir();
              if (valor == 'local') alSalirLocal();
            },
            itemBuilder: (context) => [
              PopupMenuItem(
                enabled: false,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    const Text(
                      'Sesión',
                      style: TextStyle(fontSize: 11, color: textoSuave),
                    ),
                    Text(
                      sesion?.usuario.nombreUsuario ?? '',
                      style: const TextStyle(fontWeight: FontWeight.w600),
                    ),
                    Text(
                      sesion?.dispositivo.nombre ?? '',
                      style: const TextStyle(fontSize: 12, color: textoSuave),
                    ),
                  ],
                ),
              ),
              const PopupMenuDivider(),
              const PopupMenuItem(value: 'salir', child: Text('Cerrar sesión')),
              const PopupMenuItem(
                value: 'local',
                child: Text('Salir solo en esta PC'),
              ),
            ],
          ),
        ],
      ),
    );
  }
}
