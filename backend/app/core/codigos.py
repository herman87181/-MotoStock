"""Reglas de códigos de barras de docs/04 (simbología, checksum y equivalencias).

- Se conserva el código exacto (ceros a la izquierda, mayúsculas/minúsculas).
- Solo se quitan delimitadores de transporte explícitos que añaden los lectores
  (CR, LF, TAB) en los extremos; nada más se normaliza.
- EAN-13, EAN-8 y UPC-A validan su dígito de control.
- UPC-A `012345678905` y EAN-13 `0012345678905` son el mismo artículo: se tratan
  como equivalentes al buscar y al comprobar unicidad, guardando la representación
  escaneada tal cual.

Las mismas reglas se replican en Kotlin y Dart; `tests/unit/test_codigos.py` fija los
vectores compartidos.
"""

from __future__ import annotations

from typing import Literal

FormatoCodigo = Literal[
    "EAN_13",
    "EAN_8",
    "UPC_A",
    "UPC_E",
    "CODE_128",
    "CODE_39",
    "ITF",
    "CODABAR",
]
FORMATOS: tuple[str, ...] = FormatoCodigo.__args__  # type: ignore[attr-defined]

DELIMITADORES_TRANSPORTE = "\r\n\t"
LONGITUD_NUMERICA = {"EAN_13": 13, "EAN_8": 8, "UPC_A": 12, "UPC_E": 8}


def limpiar_transporte(codigo: str) -> str:
    return codigo.strip(DELIMITADORES_TRANSPORTE)


def digito_control_gs1(cuerpo: str) -> int:
    """Dígito de control GS1 (EAN/UPC): pesos 3 y 1 desde la derecha."""
    suma = 0
    for posicion, caracter in enumerate(reversed(cuerpo)):
        suma += int(caracter) * (3 if posicion % 2 == 0 else 1)
    return (10 - suma % 10) % 10


def validar_codigo(codigo: str, formato: str) -> str | None:
    """Devuelve el motivo del rechazo, o None si el código es válido."""
    if not codigo:
        return "el código está vacío"
    if codigo != codigo.strip():
        return "el código no debe tener espacios en los extremos"
    if any(ord(c) < 32 or ord(c) == 127 for c in codigo):
        return "el código contiene caracteres de control"
    longitud = LONGITUD_NUMERICA.get(formato)
    if longitud is not None:
        if not codigo.isdigit() or not codigo.isascii() or len(codigo) != longitud:
            return f"{formato} debe tener {longitud} dígitos"
        if formato != "UPC_E" and digito_control_gs1(codigo[:-1]) != int(codigo[-1]):
            return f"dígito de control inválido para {formato}"
    if formato == "ITF" and (
        not codigo.isascii() or not codigo.isdigit() or len(codigo) % 2 != 0
    ):
        return "ITF debe tener una cantidad par de dígitos"
    if formato in {"CODE_128", "CODE_39", "CODABAR"} and not codigo.isascii():
        return f"{formato} solo admite caracteres ASCII"
    return None


def variantes_equivalentes(codigo: str) -> list[str]:
    """Representaciones del mismo artículo (UPC-A ↔ EAN-13 con cero inicial)."""
    if codigo.isascii() and codigo.isdigit():
        if len(codigo) == 12:
            return [codigo, "0" + codigo]
        if len(codigo) == 13 and codigo.startswith("0"):
            return [codigo, codigo[1:]]
    return [codigo]
