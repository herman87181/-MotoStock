SHELL := /bin/bash
ENV_FILE ?= .env
CARGAR_ENV = set -a; if [ -f $(ENV_FILE) ]; then . ./$(ENV_FILE); fi; set +a;

.PHONY: help backend-install backend-dev backend-migrate backend-lint backend-test \
	backend-test-integration backend-openapi db-up db-test-up db-down desktop-install \
	desktop-check desktop-build-linux android-build check

help: ## Muestra los comandos disponibles
	@grep -E '^[a-zA-Z0-9_-]+:.*?## ' $(MAKEFILE_LIST) | sort | awk 'BEGIN {FS = ":.*?## "}; {printf "  %-26s %s\n", $$1, $$2}'

backend-install: ## Crea backend/.venv desde uv.lock
	cd backend && uv sync --frozen

backend-dev: ## Ejecuta FastAPI en 127.0.0.1:8000 (requiere db-up)
	@$(CARGAR_ENV) cd backend && uv run uvicorn app.main:app --reload --host 127.0.0.1 --port 8000

backend-migrate: ## Aplica migraciones Alembic a la base local
	@$(CARGAR_ENV) cd backend && uv run alembic upgrade head

backend-lint: ## Ruff + mypy
	cd backend && uv run ruff check app tests && uv run mypy app tests

backend-test: ## Pruebas unitarias del backend
	cd backend && uv run pytest -m "not integration"

backend-test-integration: ## Levanta PostgreSQL 17 de pruebas y ejecuta todo pytest
	docker compose --profile test up -d db-test
	@for i in $$(seq 1 30); do \
		docker compose --profile test exec -T db-test pg_isready -U $${POSTGRES_USER:-motostock} -d motostock_test >/dev/null 2>&1 && break; \
		sleep 1; \
	done
	@$(CARGAR_ENV) cd backend && DATABASE_URL="$${TEST_DATABASE_URL}" uv run pytest

backend-openapi: ## Exporta contracts/openapi.json desde la app real
	@$(CARGAR_ENV) cd backend && uv run python ../scripts/exportar_openapi.py

db-up: ## Levanta PostgreSQL 17 local (127.0.0.1:5432)
	docker compose up -d db

db-test-up: ## Levanta PostgreSQL 17 desechable de pruebas (127.0.0.1:5433)
	docker compose --profile test up -d db-test

db-down: ## Detiene los contenedores locales sin borrar el volumen principal
	docker compose --profile test down

desktop-install: ## flutter pub get en desktop/
	cd desktop && flutter pub get

desktop-check: ## flutter analyze + test en desktop/
	cd desktop && flutter analyze && flutter test

desktop-build-linux: ## Build Linux; requiere clang, cmake, ninja y gtk3-devel
	cd desktop && flutter build linux --debug

android-build: ## Compila APK debug del esqueleto Android
	cd mobile && ./gradlew :app:assembleDebug --no-daemon

check: backend-lint backend-test desktop-check ## Validaciones rápidas sin PostgreSQL
