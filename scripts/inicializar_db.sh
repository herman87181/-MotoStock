#!/usr/bin/env bash
# Prepara roles y esquema en las bases local y de pruebas, también en volúmenes
# ya existentes. No borra datos.
set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${RAIZ}"

echo "== Base principal =="
docker compose exec -T db bash /docker-entrypoint-initdb.d/01_roles.sh

echo "== Base de pruebas =="
docker compose --profile test up -d db-test >/dev/null
for _ in $(seq 1 30); do
  docker compose --profile test exec -T db-test pg_isready -U "${POSTGRES_TEST_USER:-motostock_test}" -d motostock_test >/dev/null 2>&1 && break
  sleep 1
done
docker compose --profile test exec -T db-test bash /docker-entrypoint-initdb.d/01_roles.sh

echo "Listo. Ejecuta 'make backend-migrate' y 'make backend-migrate-test'."
