#!/usr/bin/env bash
# Crea roles separados de runtime y migración. Idempotente.
# Se ejecuta en la inicialización del contenedor y también desde
# scripts/inicializar_db.sh sobre volúmenes existentes.
set -euo pipefail

: "${POSTGRES_USER:?}"
: "${POSTGRES_DB:?}"
: "${APP_DB_USER:?}"
: "${APP_DB_PASSWORD:?}"
: "${MIGRACIONES_DB_USER:?}"
: "${MIGRACIONES_DB_PASSWORD:?}"

psql -v ON_ERROR_STOP=1 \
  --username "$POSTGRES_USER" \
  --dbname "$POSTGRES_DB" \
  -v app_user="$APP_DB_USER" \
  -v app_password="$APP_DB_PASSWORD" \
  -v mig_user="$MIGRACIONES_DB_USER" \
  -v mig_password="$MIGRACIONES_DB_PASSWORD" <<'SQL'
SELECT format(
  'CREATE ROLE %I LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS',
  :'app_user', :'app_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'app_user') \gexec

SELECT format(
  'ALTER ROLE %I LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS',
  :'app_user', :'app_password') \gexec

SELECT format(
  'CREATE ROLE %I LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS',
  :'mig_user', :'mig_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'mig_user') \gexec

SELECT format(
  'ALTER ROLE %I LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS',
  :'mig_user', :'mig_password') \gexec

SELECT format('GRANT CONNECT ON DATABASE %I TO %I', current_database(), :'app_user') \gexec
SELECT format('GRANT CONNECT ON DATABASE %I TO %I', current_database(), :'mig_user') \gexec
SELECT format('GRANT CREATE ON DATABASE %I TO %I', current_database(), :'mig_user') \gexec

CREATE SCHEMA IF NOT EXISTS motostock AUTHORIZATION :"mig_user";
ALTER SCHEMA motostock OWNER TO :"mig_user";
GRANT USAGE ON SCHEMA motostock TO :"app_user";
GRANT USAGE, CREATE ON SCHEMA motostock TO :"mig_user";

ALTER DEFAULT PRIVILEGES FOR ROLE :"mig_user" IN SCHEMA motostock
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO :"app_user";
ALTER DEFAULT PRIVILEGES FOR ROLE :"mig_user" IN SCHEMA motostock
  GRANT USAGE, SELECT ON SEQUENCES TO :"app_user";
SQL

echo "Roles y esquema motostock preparados en $POSTGRES_DB"
