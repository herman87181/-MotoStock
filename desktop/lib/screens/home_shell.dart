import 'package:material_ui/material_ui.dart';

import '../estado/app_estado.dart';
import '../theme.dart';
import '../widgets/comunes.dart';
import 'categorias_screen.dart';
import 'configuracion_screen.dart';
import 'inicio_screen.dart';
import 'inventario_screen.dart';
import 'movimientos_screen.dart';
import 'productos_screen.dart';

class SeccionApp {
  const SeccionApp(this.titulo, this.icono, this.iconoActivo);

  final String titulo;
  final IconData icono;
  final IconData iconoActivo;
}

const secciones = <SeccionApp>[
  SeccionApp('Inicio', Icons.home_outlined, Icons.home),
  SeccionApp('Productos', Icons.inventory_2_outlined, Icons.inventory_2),
  SeccionApp('Categorías', Icons.category_outlined, Icons.category),
  SeccionApp('Inventario', Icons.warehouse_outlined, Icons.warehouse),
  SeccionApp('Movimientos', Icons.history_outlined, Icons.history),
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

  Widget _contenido() {
    switch (_indice) {
      case 0:
        return PantallaInicio(state: estado, alNavegar: _seleccionar);
      case 1:
        return PantallaProductos(state: estado, alNavegar: _seleccionar);
      case 2:
        return PantallaCategorias(state: estado);
      case 3:
        return PantallaInventario(state: estado);
      case 4:
        return PantallaMovimientos(state: estado);
      default:
        return PantallaConfiguracion(state: estado);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: LayoutBuilder(
        builder: (context, restricciones) {
          final compacto = restricciones.maxWidth < 980;
          return Row(
            children: [
              if (!compacto)
                _BarraLateral(indice: _indice, alSeleccionar: _seleccionar),
              Expanded(
                child: Column(
                  children: [
                    _Encabezado(estado: estado, compacto: compacto),
                    Expanded(child: _contenido()),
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
  const _BarraLateral({required this.indice, required this.alSeleccionar});

  final int indice;
  final void Function(int) alSeleccionar;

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
            child: Container(
              padding: const EdgeInsets.all(12),
              decoration: BoxDecoration(
                color: Colors.white.withValues(alpha: 0.08),
                borderRadius: BorderRadius.circular(10),
              ),
              child: Row(
                children: [
                  const Icon(
                    Icons.cloud_off_outlined,
                    color: Color(0xFF8DE0A4),
                    size: 20,
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          '100 % local',
                          style: TextStyle(
                            color: Colors.white.withValues(alpha: 0.95),
                            fontSize: 12,
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                        Text(
                          'Sin red ni servicios externos',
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
  const _Encabezado({required this.estado, required this.compacto});

  final AppState estado;
  final bool compacto;

  @override
  Widget build(BuildContext context) {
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
            child: Column(
              mainAxisAlignment: MainAxisAlignment.center,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  estado.configuracion?.nombreNegocio ?? 'MotoStock',
                  style: Theme.of(context).textTheme.titleMedium
                      ?.copyWith(fontWeight: FontWeight.w700),
                  overflow: TextOverflow.ellipsis,
                ),
                const Text(
                  'Inventario local',
                  style: TextStyle(fontSize: 11, color: textoSuave),
                ),
              ],
            ),
          ),
          if (!compacto)
            const EtiquetaEstado(texto: 'SQLite local')
          else
            const Icon(Icons.storage_outlined, color: textoSuave),
        ],
      ),
    );
  }
}
