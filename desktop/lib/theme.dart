import 'package:material_ui/material_ui.dart';

const Color verdeMotoStock = Color(0xFF14532D);
const Color verdeClaro = Color(0xFFE8F1EA);
const Color neutroFondo = Color(0xFFF6F7F5);
const Color bordeSuave = Color(0xFFDCE3DC);
const Color textoSuave = Color(0xFF5B665C);

ThemeData temaMotoStock() {
  final esquema = ColorScheme.fromSeed(
    seedColor: verdeMotoStock,
    brightness: Brightness.light,
  );
  final base = ThemeData(colorScheme: esquema, useMaterial3: true);
  return base.copyWith(
    scaffoldBackgroundColor: neutroFondo,
    cardTheme: base.cardTheme.copyWith(
      elevation: 0,
      color: Colors.white,
      margin: EdgeInsets.zero,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(12),
        side: const BorderSide(color: bordeSuave),
      ),
    ),
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: Colors.white,
      isDense: true,
      contentPadding: const EdgeInsets.symmetric(horizontal: 12, vertical: 12),
      border: OutlineInputBorder(
        borderRadius: BorderRadius.circular(10),
        borderSide: const BorderSide(color: bordeSuave),
      ),
      enabledBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(10),
        borderSide: const BorderSide(color: bordeSuave),
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(10),
        borderSide: const BorderSide(color: verdeMotoStock, width: 1.4),
      ),
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        minimumSize: const Size(0, 44),
        padding: const EdgeInsets.symmetric(horizontal: 18),
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(10),
        ),
      ),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        minimumSize: const Size(0, 44),
        padding: const EdgeInsets.symmetric(horizontal: 18),
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(10),
        ),
      ),
    ),
    dividerTheme: const DividerThemeData(color: bordeSuave, space: 1),
    textTheme: base.textTheme.apply(
      bodyColor: const Color(0xFF1B241C),
      displayColor: const Color(0xFF1B241C),
    ),
  );
}

/// Etiquetas legibles para los estados del control comercial.
String etiquetaControl(String estado) {
  switch (estado) {
    case 'DESKTOP_ACTIVE':
      return 'PC con control';
    case 'MOBILE_ACTIVE':
      return 'Móvil con control';
    case 'TRANSFERRING':
      return 'Transferencia en curso';
    case 'UNASSIGNED':
      return 'Sin asignar';
    default:
      return estado;
  }
}

String etiquetaVenta(String estado) {
  switch (estado) {
    case 'CONFIRMADA':
      return 'Confirmada';
    case 'DEVUELTA_PARCIAL':
      return 'Devuelta parcial';
    case 'DEVUELTA_TOTAL':
      return 'Devuelta total';
    case 'ANULADA':
      return 'Anulada';
    default:
      return estado;
  }
}
