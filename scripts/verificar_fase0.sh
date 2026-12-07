#!/usr/bin/env bash
# Verificación local de fase 0. No despliega ni modifica recursos remotos.
set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${RAIZ}"

echo "== Backend: ruff =="
(cd backend && uv run ruff check app tests)

echo "== Backend: mypy =="
(cd backend && uv run mypy app tests)

echo "== Backend: pytest unitario =="
(cd backend && uv run pytest -m "not integration" -q)

echo "== Escritorio: analyze + test =="
(cd desktop && flutter analyze && flutter test)

echo "Fase 0 verificada en lo disponible. La integración PostgreSQL se ejecuta con"
echo "'make backend-test-integration' y el build Linux requiere el toolchain C++."
