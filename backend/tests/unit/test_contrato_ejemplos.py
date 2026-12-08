"""`contracts/ejemplos.json` debe validar contra los schemas reales de la API."""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

import pytest
from app.core.errors import ErrorRespuesta
from app.modules.control.schemas import ControlActivateInicial, ControlCancel, ControlRelease
from app.modules.products.schemas import ProductoAlta
from app.modules.sales.schemas import VentaAlta
from app.modules.sync.schemas import PushEntrada, ResolucionEntrada
from pydantic import BaseModel

EJEMPLOS: dict[str, Any] = json.loads(
    (Path(__file__).resolve().parents[3] / "contracts" / "ejemplos.json").read_text(
        encoding="utf-8"
    )
)

CASOS: list[tuple[str, type[BaseModel]]] = [
    ("alta_producto_offline", ProductoAlta),
    ("venta", VentaAlta),
    ("push", PushEntrada),
    ("error_stock", ErrorRespuesta),
    ("error_validacion", ErrorRespuesta),
    ("error_login_bloqueado", ErrorRespuesta),
    ("control_activate_inicial", ControlActivateInicial),
    ("control_release_movil", ControlRelease),
    ("control_cancel", ControlCancel),
    ("resolucion_vincular_recibo", ResolucionEntrada),
    ("resolucion_registrar_reconciliada", ResolucionEntrada),
    ("resolucion_declarar_no_ocurrida", ResolucionEntrada),
]


@pytest.mark.parametrize(("clave", "modelo"), CASOS)
def test_ejemplo_valida_contra_schema(clave: str, modelo: type[BaseModel]) -> None:
    modelo.model_validate(EJEMPLOS[clave])


def test_cabeceras_de_mutacion_completas() -> None:
    assert set(EJEMPLOS["cabeceras_mutacion_rest"]) == {
        "Idempotency-Key",
        "X-Control-Version",
        "X-Generacion-Servidor",
    }
