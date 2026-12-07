#!/usr/bin/env bash
# E2E del cliente de escritorio contra la API real sobre la base desechable *_test.
# Nunca usa la base principal: exige que TEST_DATABASE_URL termine en _test.
set -euo pipefail
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
set -a; [ -f "$RAIZ/.env" ] && . "$RAIZ/.env"; set +a
: "${TEST_DATABASE_URL:?Falta TEST_DATABASE_URL}"
case "$TEST_DATABASE_URL" in *_test) ;; *) echo "TEST_DATABASE_URL debe terminar en _test" >&2; exit 1;; esac
FLUTTER="${FLUTTER:-$(command -v flutter || echo "$HOME/.local/share/flutter/bin/flutter")}"
PUERTO="${E2E_PUERTO:-8011}"
USUARIO="e2e_$(date +%s)"
REGISTRO="$(mktemp -t motostock_e2e_XXXX.log)"
PASSWORD="$(head -c 24 /dev/urandom | base64 | tr -d '/+=' | cut -c1-20)"

cd "$RAIZ/backend"
: "${TEST_ADMIN_DATABASE_URL:?Falta TEST_ADMIN_DATABASE_URL}"
case "$TEST_ADMIN_DATABASE_URL" in *_test) ;; *) echo "TEST_ADMIN_DATABASE_URL debe terminar en _test" >&2; exit 1;; esac
uv run python -c 'import os, sqlalchemy as sa
e = sa.create_engine(os.environ["TEST_ADMIN_DATABASE_URL"], isolation_level="AUTOCOMMIT")
with e.connect() as c: c.execute(sa.text("DROP SCHEMA IF EXISTS motostock CASCADE"))'
DATABASE_URL="$TEST_MIGRATION_DATABASE_URL" MIGRATION_DATABASE_URL="$TEST_MIGRATION_DATABASE_URL" \
  APP_ENV=test uv run alembic upgrade head >/dev/null
DATABASE_URL="$TEST_DATABASE_URL" APP_ENV=test MOTOSTOCK_PASSWORD="$PASSWORD" \
  uv run python -m app.cli crear-propietario --usuario "$USUARIO" --nombre-negocio "Taller e2e" >/dev/null

DATABASE_URL="$TEST_DATABASE_URL" APP_ENV=test LOG_LEVEL=WARNING \
  uv run uvicorn app.main:app --host 127.0.0.1 --port "$PUERTO" >"$REGISTRO" 2>&1 &
PID=$!
trap 'kill $PID 2>/dev/null || true; echo "Registro del backend: $REGISTRO"' EXIT
for _ in $(seq 1 30); do
  curl -fsS "http://127.0.0.1:$PUERTO/api/v1/health/ready" >/dev/null 2>&1 && break
  sleep 0.5
done

cd "$RAIZ/desktop"
MOTOSTOCK_E2E_URL="http://127.0.0.1:$PUERTO/api/v1" MOTOSTOCK_E2E_USUARIO="$USUARIO" \
  MOTOSTOCK_E2E_PASSWORD="$PASSWORD" "$FLUTTER" test test/e2e
