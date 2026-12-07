import 'package:material_ui/material_ui.dart';

import '../api/api_exception.dart';
import '../theme.dart';

String mensajeDeError(Object error) {
  if (error is ApiException) return error.mensaje;
  return 'Ocurrió un error inesperado: $error';
}

void mostrarSnack(BuildContext context, String mensaje, {bool error = false}) {
  ScaffoldMessenger.of(context)
    ..hideCurrentSnackBar()
    ..showSnackBar(
      SnackBar(
        content: Text(mensaje),
        backgroundColor: error ? const Color(0xFF9B1C1C) : verdeMotoStock,
        behavior: SnackBarBehavior.floating,
      ),
    );
}

Future<bool> confirmar(
  BuildContext context, {
  required String titulo,
  required String mensaje,
  String accion = 'Confirmar',
}) async {
  final resultado = await showDialog<bool>(
    context: context,
    builder: (contexto) => AlertDialog(
      title: Text(titulo),
      content: Text(mensaje),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(contexto).pop(false),
          child: const Text('Cancelar'),
        ),
        FilledButton(
          onPressed: () => Navigator.of(contexto).pop(true),
          child: Text(accion),
        ),
      ],
    ),
  );
  return resultado ?? false;
}

class EtiquetaEstado extends StatelessWidget {
  const EtiquetaEstado({super.key, required this.texto, this.color});

  final String texto;
  final Color? color;

  @override
  Widget build(BuildContext context) {
    final base = color ?? verdeMotoStock;
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
      decoration: BoxDecoration(
        color: base.withValues(alpha: 0.1),
        borderRadius: BorderRadius.circular(999),
        border: Border.all(color: base.withValues(alpha: 0.3)),
      ),
      child: Text(
        texto,
        style: TextStyle(
          color: base,
          fontSize: 12,
          fontWeight: FontWeight.w600,
        ),
      ),
    );
  }
}

class Tarjeta extends StatelessWidget {
  const Tarjeta({
    super.key,
    required this.child,
    this.titulo,
    this.acciones = const [],
    this.padding = const EdgeInsets.all(18),
  });

  final Widget child;
  final String? titulo;
  final List<Widget> acciones;
  final EdgeInsets padding;

  @override
  Widget build(BuildContext context) {
    return Card(
      child: Padding(
        padding: padding,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          mainAxisSize: MainAxisSize.min,
          children: [
            if (titulo != null)
              Padding(
                padding: const EdgeInsets.only(bottom: 14),
                child: Row(
                  children: [
                    Expanded(
                      child: Text(
                        titulo!,
                        style: Theme.of(context).textTheme.titleMedium
                            ?.copyWith(fontWeight: FontWeight.w700),
                      ),
                    ),
                    ...acciones,
                  ],
                ),
              ),
            child,
          ],
        ),
      ),
    );
  }
}

class MensajeVacio extends StatelessWidget {
  const MensajeVacio({
    super.key,
    required this.titulo,
    this.detalle,
    this.icono = Icons.inbox_outlined,
    this.accion,
  });

  final String titulo;
  final String? detalle;
  final IconData icono;
  final Widget? accion;

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(28),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(icono, size: 42, color: textoSuave),
            const SizedBox(height: 12),
            Text(
              titulo,
              textAlign: TextAlign.center,
              style: Theme.of(context).textTheme.titleMedium,
            ),
            if (detalle != null) ...[
              const SizedBox(height: 6),
              Text(
                detalle!,
                textAlign: TextAlign.center,
                style: const TextStyle(color: textoSuave),
              ),
            ],
            if (accion != null) ...[const SizedBox(height: 16), accion!],
          ],
        ),
      ),
    );
  }
}

class Dato extends StatelessWidget {
  const Dato({
    super.key,
    required this.etiqueta,
    required this.valor,
    this.destacado = false,
  });

  final String etiqueta;
  final String valor;
  final bool destacado;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        Text(
          etiqueta,
          style: const TextStyle(fontSize: 12, color: textoSuave),
        ),
        const SizedBox(height: 2),
        Text(
          valor,
          style: TextStyle(
            fontSize: destacado ? 22 : 16,
            fontWeight: destacado ? FontWeight.w800 : FontWeight.w600,
          ),
        ),
      ],
    );
  }
}

class Cargando extends StatelessWidget {
  const Cargando({super.key, this.mensaje = 'Cargando…'});

  final String mensaje;

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          const CircularProgressIndicator(),
          const SizedBox(height: 12),
          Text(mensaje, style: const TextStyle(color: textoSuave)),
        ],
      ),
    );
  }
}

class Aviso extends StatelessWidget {
  const Aviso({
    super.key,
    required this.texto,
    this.esError = false,
  });

  final String texto;
  final bool esError;

  @override
  Widget build(BuildContext context) {
    final color = esError ? const Color(0xFF9B1C1C) : const Color(0xFF8A6D00);
    final fondo = esError ? const Color(0xFFFDECEC) : const Color(0xFFFFF6DA);
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
      decoration: BoxDecoration(
        color: fondo,
        borderRadius: BorderRadius.circular(10),
        border: Border.all(color: color.withValues(alpha: 0.3)),
      ),
      child: Row(
        children: [
          Icon(
            esError ? Icons.error_outline : Icons.info_outline,
            size: 18,
            color: color,
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Text(texto, style: TextStyle(color: color, fontSize: 13)),
          ),
        ],
      ),
    );
  }
}
