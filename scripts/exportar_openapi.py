#!/usr/bin/env python3
"""Exporta el OpenAPI real de la aplicación. No contiene secretos.

Uso:
    cd backend && uv run python ../scripts/exportar_openapi.py
    make backend-openapi
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
BACKEND = RAIZ / "backend"
SALIDA = RAIZ / "contracts" / "openapi.json"

# Permite importar `app` sin instalar el proyecto como paquete editable.
sys.path.insert(0, str(BACKEND))

from app.main import app  # noqa: E402


def main() -> int:
    SALIDA.parent.mkdir(parents=True, exist_ok=True)
    SALIDA.write_text(
        json.dumps(app.openapi(), ensure_ascii=False, indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    print(f"OpenAPI escrito en {SALIDA}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
