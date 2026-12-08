/// Reglas de códigos de barras (docs/04), equivalentes a `backend/app/core/codigos.py`
/// y fijadas por `contracts/vectores_compartidos.json`.
library;

const formatosCodigo = <String>[
  'EAN_13',
  'EAN_8',
  'UPC_A',
  'UPC_E',
  'CODE_128',
  'CODE_39',
  'ITF',
  'CODABAR',
];

const _longitudNumerica = {'EAN_13': 13, 'EAN_8': 8, 'UPC_A': 12, 'UPC_E': 8};
final _digitosAscii = RegExp(r'^[0-9]+$');

/// Quita solo los delimitadores que añaden los lectores (CR, LF, TAB) en los
/// extremos; el resto del código se conserva tal cual.
String limpiarTransporte(String codigo) {
  var inicio = 0;
  var fin = codigo.length;
  bool delimitador(int unidad) => unidad == 13 || unidad == 10 || unidad == 9;
  while (inicio < fin && delimitador(codigo.codeUnitAt(inicio))) {
    inicio++;
  }
  while (fin > inicio && delimitador(codigo.codeUnitAt(fin - 1))) {
    fin--;
  }
  return codigo.substring(inicio, fin);
}

/// Dígito de control GS1 (EAN/UPC): pesos 3 y 1 desde la derecha.
int digitoControlGs1(String cuerpo) {
  var suma = 0;
  for (var i = 0; i < cuerpo.length; i++) {
    final digito = cuerpo.codeUnitAt(cuerpo.length - 1 - i) - 48;
    suma += digito * (i.isEven ? 3 : 1);
  }
  return (10 - suma % 10) % 10;
}

bool _esAscii(String texto) => texto.codeUnits.every((u) => u < 128);

/// Motivo del rechazo, o null si el código es válido para el formato.
String? validarCodigo(String codigo, String formato) {
  if (codigo.isEmpty) return 'El código está vacío.';
  if (codigo != codigo.trim()) {
    return 'El código no debe tener espacios en los extremos.';
  }
  if (codigo.codeUnits.any((u) => u < 32 || u == 127)) {
    return 'El código contiene caracteres de control.';
  }
  final longitud = _longitudNumerica[formato];
  if (longitud != null) {
    if (!_digitosAscii.hasMatch(codigo) || codigo.length != longitud) {
      return '$formato debe tener $longitud dígitos.';
    }
    final cuerpo = codigo.substring(0, codigo.length - 1);
    final control = codigo.codeUnitAt(codigo.length - 1) - 48;
    if (formato != 'UPC_E' && digitoControlGs1(cuerpo) != control) {
      return 'Dígito de control inválido para $formato.';
    }
  }
  if (formato == 'ITF' &&
      (!_digitosAscii.hasMatch(codigo) || codigo.length.isOdd)) {
    return 'ITF debe tener una cantidad par de dígitos.';
  }
  if ({'CODE_128', 'CODE_39', 'CODABAR'}.contains(formato) &&
      !_esAscii(codigo)) {
    return '$formato solo admite caracteres ASCII.';
  }
  return null;
}

/// Representaciones del mismo artículo (UPC-A ↔ EAN-13 con cero inicial).
List<String> variantesEquivalentes(String codigo) {
  if (_digitosAscii.hasMatch(codigo)) {
    if (codigo.length == 12) return [codigo, '0$codigo'];
    if (codigo.length == 13 && codigo.startsWith('0')) {
      return [codigo, codigo.substring(1)];
    }
  }
  return [codigo];
}
