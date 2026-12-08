"""Equivalencia de reglas de dinero y códigos con los vectores compartidos.

`contracts/vectores_compartidos.json` es la fuente que también ejecutan las pruebas de
Kotlin (Android) y Dart (escritorio). Si este archivo falla, las tres implementaciones
dejarían de coincidir.
"""

from __future__ import annotations

import json
import uuid
from pathlib import Path
from typing import Any

import pytest
from app.core.codigos import validar_codigo, variantes_equivalentes
from app.modules.inventory.service import NAMESPACE_AJUSTE_CONTEO
from app.modules.sales.service import importe_devolucion, repartir_descuento

VECTORES: dict[str, Any] = json.loads(
    (Path(__file__).resolve().parents[3] / "contracts" / "vectores_compartidos.json").read_text(
        encoding="utf-8"
    )
)


@pytest.mark.parametrize("caso", VECTORES["reparto_descuento"])
def test_reparto_descuento(caso: dict[str, Any]) -> None:
    resultado = repartir_descuento(caso["subtotales"], caso["descuento"], caso["claves"])
    assert resultado == caso["esperado"]
    assert sum(resultado) == caso["descuento"]


@pytest.mark.parametrize("caso", VECTORES["reparto_descuento"])
def test_reparto_no_depende_del_orden_de_lineas(caso: dict[str, Any]) -> None:
    """H-28: invertir el orden de las líneas no cambia lo asignado a cada clave."""
    original = dict(
        zip(
            caso["claves"],
            repartir_descuento(caso["subtotales"], caso["descuento"], caso["claves"]),
            strict=True,
        )
    )
    invertido = dict(
        zip(
            caso["claves"][::-1],
            repartir_descuento(caso["subtotales"][::-1], caso["descuento"], caso["claves"][::-1]),
            strict=True,
        )
    )
    assert original == invertido


@pytest.mark.parametrize("caso", VECTORES["importe_devolucion"])
def test_importe_devolucion(caso: dict[str, Any]) -> None:
    devueltas = importe = 0
    for paso in caso["pasos"]:
        calculado = importe_devolucion(
            caso["total_linea"], caso["cantidad_vendida"], devueltas, importe, paso["cantidad"]
        )
        assert calculado == paso["importe"]
        devueltas += paso["cantidad"]
        importe += calculado
        assert importe <= caso["total_linea"]
    if devueltas == caso["cantidad_vendida"]:
        assert importe == caso["total_linea"]


@pytest.mark.parametrize("caso", VECTORES["validacion_codigos"])
def test_validacion_codigos(caso: dict[str, Any]) -> None:
    assert (validar_codigo(caso["codigo"], caso["formato"]) is None) is caso["valido"]


@pytest.mark.parametrize("caso", VECTORES["equivalencias_codigo"])
def test_equivalencias_codigo(caso: dict[str, Any]) -> None:
    assert variantes_equivalentes(caso["codigo"]) == caso["variantes"]


@pytest.mark.parametrize("caso", VECTORES["ajuste_conteo"]["casos"])
def test_id_de_ajuste_de_conteo(caso: dict[str, Any]) -> None:
    """El cliente reconoce el ajuste de su conteo por este ID determinista."""
    assert VECTORES["ajuste_conteo"]["namespace"] == str(NAMESPACE_AJUSTE_CONTEO)
    calculado = uuid.uuid5(NAMESPACE_AJUSTE_CONTEO, caso["conteo_id"])
    assert str(calculado) == caso["operacion_ajuste_id"]
