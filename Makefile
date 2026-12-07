SHELL := /bin/bash
ENV_FILE ?= .env
CARGAR_ENV = set -a; if [ -f $(ENV_FILE) ]; then . ./$(ENV_FILE); fi; set +a;
FLUTTER ?= $(shell command -v flutter 2>/dev/null || echo $(HOME)/.local/share/flutter/bin/flutter)

.PHONY: help backend-install backend-dev backend-migrate backend-migrate-test \
	backend-lint backend-test backend-test-integration backend-openapi db-up db-init \
	db-test-up db-down desktop-install desktop-check desktop-e2e desktop-build-linux android-build check

help: ## Muestra los comandos disponibles
	@grep -E '^[a-zA-Z0-9_-]+:.*?## ' $(MAKEFILE_LIST) | sort | awk 'BEGIN {FS = ":.*?## "}; {printf "  %-26s %s\n", $$1, $$2}'

backend-install: ## Crea backend/.venv desde uv.lock
	cd backend && uv sync --frozen

backend-dev: ## Ejecuta FastAPI en 127.0.0.1:8000 (requiere db-up y db-init)
	@$(CARGAR_ENV) cd backend && uv run uvicorn app.main:app --reload --host 127.0.0.1 --port 8000

backend-migrate: ## Aplica migraciones Alembic a la base local con rol de migración
	@$(CARGAR_ENV) cd backend && uv run alembic upgrade head

backend-migrate-test: ## Aplica migraciones a la base desechable de pruebas
	@$(CARGAR_ENV) cd backend && DATABASE_URL="$${TEST_MIGRATION_DATABASE_URL}" MIGRATION_DATABASE_URL="$${TEST_MIGRATION_DATABASE_URL}" uv run alembic upgrade head

backend-lint: ## Ruff + mypy
	cd backend && uv run ruff check app tests && uv run mypy app tests

backend-test: ## Pruebas unitarias del backend
	@$(CARGAR_ENV) cd backend && uv run pytest -m "not integration"

backend-test-integration: ## Levanta PostgreSQL 17 de pruebas y ejecuta todo pytest
	docker compose --profile test up -d db-test
	@ok=0; for i in $$(seq 1 30); do \
		if docker compose --profile test exec -T db-test pg_isready -U "$${POSTGRES_TEST_USER}" -d motostock_test >/dev/null 2>&1; then ok=1; break; fi; \
		sleep 1; \
	done; \
	if [ "$$ok" != "1" ]; then echo "La base de pruebas no quedó lista" >&2; exit 1; fi
	@$(CARGAR_ENV) cd backend && uv run pytest

backend-openapi: ## Exporta contracts/openapi.json desde la app real
	@$(CARGAR_ENV) cd backend && uv run python ../scripts/exportar_openapi.py

db-up: ## Levanta PostgreSQL 17 local (127.0.0.1:5432)
	docker compose up -d db

db-init: ## Crea roles runtime/migración y esquema motostock (idempotente)
	@$(CARGAR_ENV) bash scripts/inicializar_db.sh

db-test-up: ## Levanta PostgreSQL 17 desechable de pruebas (127.0.0.1:5433)
	docker compose --profile test up -d db-test

db-down: ## Detiene los contenedores locales sin borrar el volumen principal
	docker compose --profile test down

desktop-install: ## flutter pub get en desktop/
	cd desktop && $(FLUTTER) pub get

desktop-check: ## flutter analyze + test en desktop/
	cd desktop && $(FLUTTER) analyze && $(FLUTTER) test

desktop-e2e: ## Cliente de escritorio contra la API real sobre la base *_test (requiere db-test-up)
	FLUTTER=$(FLUTTER) bash scripts/e2e_escritorio.sh

desktop-build-linux: ## Build Linux; requiere clang, cmake, ninja y gtk3-devel
	cd desktop && $(FLUTTER) build linux --debug

android-build: ## Compila APK debug del esqueleto Android
	cd mobile && ./gradlew :app:assembleDebug --no-daemon

check: backend-lint backend-test desktop-check ## Validaciones rápidas sin PostgreSQL
