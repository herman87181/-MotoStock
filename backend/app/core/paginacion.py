"""Cursores opacos para listados (no para sincronización)."""

from __future__ import annotations

import base64
import json
from typing import Any

from app.core.errors import ErrorMotoStock


def codificar_cursor(datos: dict[str, Any]) -> str:
    crudo = json.dumps(datos, separators=(",", ":"), sort_keys=True).encode("utf-8")
    return base64.urlsafe_b64encode(crudo).decode("ascii").rstrip("=")


def decodificar_cursor(cursor: str | None) -> dict[str, Any] | None:
    if not cursor:
        return None
    try:
        relleno = "=" * (-len(cursor) % 4)
        datos = json.loads(base64.urlsafe_b64decode(cursor + relleno))
    except (ValueError, json.JSONDecodeError) as exc:
        raise ErrorMotoStock("CURSOR_INVALIDO", "Cursor inválido.", status_code=422) from exc
    if not isinstance(datos, dict):
        raise ErrorMotoStock("CURSOR_INVALIDO", "Cursor inválido.", status_code=422)
    return datos


def limite_valido(limite: int) -> int:
    if limite < 1 or limite > 200:
        raise ErrorMotoStock("LIMITE_INVALIDO", "limite debe estar entre 1 y 200.", status_code=422)
    return limite
