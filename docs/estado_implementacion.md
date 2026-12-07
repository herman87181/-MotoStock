# Estado de implementación — MotoStock

> Registro acumulativo por fase. Solo el propietario aprueba el paso a la fase
> siguiente. Este documento no sustituye la especificación de `docs/`.

## Fase 0 — Diagnóstico, versiones y esqueleto verificable

- **Estado:** `LISTA_PARA_AUDITORIA`
- **Fecha:** 2026-12-07
- **Alcance:** diagnóstico del equipo, ADR de versiones, monorepo mínimo, comandos
  locales, CI inicial. Sin código comercial, sin migraciones de negocio, sin
  recursos remotos.
- **Commit/diff:** repositorio local inicializado en esta fase; ver el commit
  `fase 0: linea base verificable`. No existe remoto ni se ha hecho push.

### Entorno diagnosticado (real)

| Herramienta | Valor observado |
|---|---|
| Sistema | Fedora Linux 45, kernel 7.3.4-300.fc45.x86_64 |
| git | 2.56.1 |
| Docker / Compose | 29.9.3 / 5.7.0 |
| Python del sistema | 3.15.2 (no usado para el backend) |
| Python del backend | 3.13.16 vía uv |
| uv | 0.12.23 |
| JDK | Temurin/OpenJDK 17.0.21 |
| Flutter / Dart | 3.50.2 stable / 3.14.2 |
| Gradle | 9.6.0 (wrapper) |
| Android SDK | Platform 37.2, build-tools 36.0.0, minSdk 26, targetSdk 37 |
| PostgreSQL local | 17.12 (`postgres:17-alpine`) |

Versiones y justificación completa: `docs/decisiones/ADR-0001-versiones-fase-0.md`.

### Estructura creada

```
backend/    FastAPI modular mínimo: salud, configuración, motor SQLAlchemy,
            Alembic vacío, Dockerfile, pruebas.
desktop/    Esqueleto Flutter Linux/Windows (pantalla de fase 0).
mobile/     Esqueleto Android nativo Kotlin + Compose Material 3.
contracts/  ejemplos.json (línea base) + openapi.json exportado.
scripts/    diagnóstico, verificación de fase 0 y exportación de OpenAPI.
docs/       especificación intacta + decisiones/ADR + este estado.
.github/    CI inicial: backend, escritorio Linux/Windows, Android, secretos.
```

### Cambios por archivo

- `backend/app/main.py`, `backend/app/core/{config,db,health}.py`: aplicación
  FastAPI con `/api/v1/health/live` y `/api/v1/health/ready` (este último consulta
  PostgreSQL y devuelve 503 sanitizado si no está disponible).
- `backend/tests/unit/test_health.py`, `backend/tests/unit/test_health_failure.py`,
  `backend/tests/conftest.py`: pruebas unitarias e integración real.
- `backend/pyproject.toml`, `backend/uv.lock`: dependencias fijadas y herramientas.
- `backend/alembic.ini`, `backend/migrations/`: andamiaje Alembic sin revisiones
  (las 25 tablas corresponden a la fase 1).
- `backend/Dockerfile`, `backend/.dockerignore`: imagen sin privilegios.
- `desktop/`: proyecto Flutter con `flutter_lints`, prueba de widget y pantalla
  que muestra la identidad y el estado de fase.
- `mobile/`: proyecto Gradle con AGP 9.5.3, Kotlin/Compose, tema Material 3 y
  `MainActivity` mínimo.
- `docker-compose.yml`: PostgreSQL principal (5432) y base desechable de pruebas
  (perfil `test`, 5433) con health checks y backend.
- `.env.example`, `.gitignore`, `Makefile`, `scripts/`.
- `.github/workflows/{backend,desktop,android,secretos}.yml`.
- `contracts/openapi.json`: exportado desde la app real, no escrito a mano.

### Comandos ejecutados y resultados reales

| Comando | Resultado |
|---|---|
| `uv sync --frozen` (backend) | entorno creado desde `uv.lock` |
| `uv run ruff check app tests` | sin hallazgos |
| `uv run mypy app tests` | sin errores |
| `uv run pytest -m "not integration"` | 2 pruebas pasadas |
| `make backend-test-integration` (PostgreSQL 17 real) | 3 pruebas pasadas en 0.69 s |
| `uv run alembic upgrade head` sobre base vacía | correcto (sin revisiones aún) |
| `docker compose build backend` | imagen construida |
| `docker compose up -d backend` | contenedor `healthy` |
| `curl /api/v1/health/live` | HTTP 200 |
| `curl /api/v1/health/ready` (DB arriba) | HTTP 200 `{"estado":"listo","base_datos":"ok"}` |
| `curl /api/v1/health/ready` (DB detenida) | HTTP 503 sanitizado |
| `flutter analyze` (desktop) | `No issues found!` |
| `flutter test` (desktop) | 1 prueba pasada |
| `./gradlew :app:assembleDebug` (mobile) | `BUILD SUCCESSFUL`; APK 13 MB |
| `make backend-openapi` | `contracts/openapi.json` generado |

### Pruebas

| Suite | Pasadas | Fallidas | Omitidas | Entorno |
|---|---|---|---|---|
| Backend unitarias | 2 | 0 | 0 | Python 3.13.16 |
| Backend integración | 1 | 0 | 0 | PostgreSQL 17.12 real |
| Flutter widget | 1 | 0 | 0 | Flutter 3.50.2 Linux |
| Android build | 1 build | 0 | 0 | JDK 17, AGP 9.5.3, SDK 37.2 |

No se declaran ejecutadas pruebas que no se hayan corrido. La matriz AC-01…AC-53
de `docs/10_implementacion_pruebas.md` sigue **pendiente**: corresponde a fases
posteriores.

### Criterios de salida de fase 0

- [x] Herramientas diagnosticadas y versiones fijadas (ADR-0001).
- [x] Estructura mínima backend/desktop/mobile y comandos en README/Makefile.
- [x] Verificación local real (lint, tipado, pruebas, build Android, Docker,
      OpenAPI).
- [x] CI inicial definido (sin ejecución remota: no hay remoto).
- [x] Sin recursos remotos, sin despliegues, sin credenciales reales, sin tocar
      otros proyectos.

### Limitaciones y pendientes conocidos

1. **Build Linux de Flutter no ejecutado:** falta `clang`, `cmake`, `ninja` y
   `gtk3-devel`. No se instalaron porque requieren `sudo`/permiso del usuario.
   Comando pendiente: `make desktop-build-linux` tras instalar el toolchain.
2. **Build Windows:** requiere un runner Windows; el workflow ya lo define, pero
   no se ejecutó localmente (imposible en Fedora).
3. **Dispositivo Android físico:** no probado; solo se compiló el APK debug.
4. **Migraciones:** el directorio de Alembic no tiene revisiones; la fase 1 debe
   crear el esquema, probar upgrade/downgrade/re-upgrade y privilegios por rol.
5. **CI:** los workflows no se han ejecutado en GitHub porque el repositorio es
   local y no se creó remoto (requiere autorización explícita).
6. **OpenAPI:** solo cubre salud en esta fase; el contrato comercial se publica
   en fases 2–4.

### Riesgos abiertos

- El toolchain C++ ausente impide verificar el build de escritorio Linux hasta
  que el usuario autorice instalar paquetes.
- Las versiones de AGP/Compose/SDK son recientes; cualquier actualización exige
  ADR y builds en Linux, Windows y Android.
- PostgreSQL 17 local debe permanecer alineado con la versión documentada de
  Supabase al desplegar.

### Siguiente fase recomendada

**Fase 1:** PostgreSQL local, modelos SQLAlchemy, migración inicial con las 25
tablas, restricciones, roles `motostock_migraciones`/`motostock_app`, fixtures y
pruebas de upgrade/downgrade/re-upgrade. No iniciar hasta aprobación del
propietario.
