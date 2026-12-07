# Auditoría técnica independiente — MotoStock, fase 0

| Campo | Valor |
|---|---|
| Fase auditada | 0 — Diagnóstico, versiones y esqueleto verificable |
| Commit auditado | `c83f594` (`fase 0: linea base verificable`), único commit de `master` |
| Árbol de trabajo | limpio al iniciar y al terminar la auditoría; sin remotos Git configurados |
| Fecha | 2026-12-07 |
| Auditor | Claude Code (independiente de OpenCode) |
| Entorno | Fedora Linux 45, kernel 7.3.4, Docker 29.9.3 / Compose 5.7.0, uv 0.12.23, JDK 17.0.21, Flutter 3.50.2 |
| Dictamen | **REQUIERE_CORRECCIONES** (ver §9) |

No se modificó código de implementación. El único archivo creado es este informe.

---

## 1. Resumen ejecutivo

La fase 0 está bien encaminada. El stack aprobado se respeta, todas las versiones
fijadas existen en las fuentes oficiales y son compatibles entre sí, los lockfiles
reproducen las instalaciones y todas las verificaciones que permite el entorno se
pudieron reproducir: lint, tipado, pruebas, Alembic, imagen Docker, health checks,
build Linux de Flutter y APK Android. No hay secretos reales en el repositorio ni en
su historial, los puertos están ligados a `127.0.0.1` y no se crearon recursos
remotos.

Aun así, conviene corregir algunas cosas **antes de abrir la fase 1**:

1. **ALTO — la base de pruebas no está aislada por construcción.** `conftest.py`
   solo usa la base de pruebas si `DATABASE_URL` no existe. Si la variable ya está
   definida (shell con `.env` cargado, o VS Code, que carga `.env` por defecto),
   las pruebas apuntan a la base principal. Lo comprobé: con `.env` cargado, la
   URL efectiva es `127.0.0.1:5432/motostock`. Hoy las pruebas solo ejecutan
   `SELECT 1`, pero la fase 1 introduce `alembic downgrade base` y fixtures
   destructivas.
2. **MEDIO — pruebas que no detectan fallos reales.** Un mutante que oculta la
   caída de la base en `check_database` pasa las 3 pruebas, con la base arriba y
   con la base caída.
3. **MEDIO — la separación de roles runtime/migración no está preparada.** El
   backend se conecta como superusuario de PostgreSQL y Alembic usa la misma URL
   que el runtime. La especificación pide `motostock_app` sin DDL y una
   `MIGRATION_DATABASE_URL` separada.
4. **MEDIO — `make check`, documentado en el README, falla en una shell normal**
   (`flutter: orden no encontrada`): Flutter está instalado fuera del `PATH` y esto
   no está documentado.

También hay observaciones menores sobre reproducibilidad de imágenes y CI,
configuración, logging y algunas inexactitudes del informe de OpenCode. Por
ejemplo, `gtk3-devel` se declaró ausente cuando estaba instalado desde el
2026-12-03. Ningún hallazgo es CRÍTICO.

---

## 2. Evaluación de cumplimiento de la especificación

### 2.1 Criterios de salida de fase 0 (`docs/10_implementacion_pruebas.md`)

| Criterio | Estado | Evidencia |
|---|---|---|
| Diagnóstico de entorno (Fedora, git, Docker, Python, Flutter, Android SDK/JDK) | Cumple, con inexactitud menor | `scripts/diagnostico.sh` ejecutado; ver B7 sobre `gtk3-devel` |
| ADR de versiones | Cumple | `docs/decisiones/ADR-0001-versiones-fase-0.md`; versiones verificadas en §4.1 |
| Versiones fijadas y lockfiles | Cumple, con observaciones | `uv.lock` (hashes), `pubspec.lock` (sha256), wrapper Gradle verificado; ver B4/B5 |
| Estructura mínima y CI inicial | Cumple | backend/desktop/mobile/contracts/scripts/.github |
| README con comandos | Cumple parcialmente | `make check` falla sin Flutter en `PATH` (M3) |
| Sin recursos remotos | Cumple | `git remote -v` vacío; no hay referencias a Render/Supabase fuera de documentación |
| `docs/estado_implementacion.md` y ADR | Cumple, con inexactitudes | ver B7 |

### 2.2 Stack aprobado

| Elemento | Estado | Comentario |
|---|---|---|
| Python + FastAPI | Cumple | FastAPI 0.165.2, Python 3.13 |
| SQLAlchemy + Alembic | Cumple | SQLAlchemy 2.1.10, Alembic 1.20.1; motor síncrono, como recomienda `03_arquitectura.md` |
| PostgreSQL local Docker | Cumple | `postgres:17-alpine` (17.12), puertos en loopback |
| Supabase/Render solo producción futura | Cumple | no se crearon recursos ni configuraciones |
| Android Kotlin + Compose | Cumple | AGP 9.5.3, Kotlin 2.4.21 (Kotlin integrado de AGP 9), Compose BOM 2026.12.00 |
| Flutter desktop Linux/Windows | Cumple | Flutter 3.50.2; usa `material_ui`, el paquete oficial de `flutter.dev` que sustituye a `package:flutter/material.dart`, deprecado en 3.50 |
| Monorepositorio | Cumple | estructura acorde a `03_arquitectura.md` (falta `infra/`, no necesario en fase 0) |
| Autenticación propia / WS propios | No aplica en fase 0 | sin Supabase Auth ni Realtime; nada implementado prematuramente |

**Dependencias innecesarias o sobreingeniería:** no se encontraron. Hay dos
dependencias que parecen inusuales a primera vista y las verifiqué:

- `httpx2==2.18.1` (dev): fork mantenido por Pydantic (`github.com/pydantic/httpx2`).
  `starlette 1.10.0` lo importa con preferencia en `starlette/testclient.py:26` y
  marca `httpx` como deprecado. Es legítimo.
- `material_ui` 1.12.0: publicado por `flutter.dev` (API de pub.dev). El framework
  local marca `package:flutter/material.dart` como deprecado en su favor.

**Funcionalidad fuera de alcance:** ninguna. No hay costos, ganancias, fotos,
clientes, caja, facturación ni roles.

---

## 3. Hallazgos clasificados por gravedad

Resumen: **0 CRÍTICO · 1 ALTO · 3 MEDIO · 7 BAJO · 8 INFORMATIVO**.

### ALTO

#### A1 — La base de pruebas no está aislada por construcción

- **Archivos:** `backend/tests/conftest.py:6-9`, `backend/app/core/db.py:12-21`,
  `docker-compose.yml:26-27`, `Makefile:33`.
- **Descripción:** `conftest.py` usa `os.environ.setdefault("DATABASE_URL", ...)`.
  Si `DATABASE_URL` ya existe en el entorno, se conserva, aunque apunte a la base
  principal. No hay ninguna salvaguarda (nombre de base `*_test`, puerto, variable
  exclusiva de pruebas) que impida ejecutar pytest contra `motostock`. Además, la
  base principal y la de pruebas comparten usuario y contraseña
  (`docker-compose.yml:9-10` y `:26-27`), así que nada impide la conexión
  cruzada. Por último, el motor SQLAlchemy se crea al importar `app.core.db`, lo
  que hace que el aislamiento dependa del orden de importación.
- **Evidencia reproducible:**
  ```bash
  cd backend
  # a) sin variables → base de pruebas
  env -u DATABASE_URL uv run python -c "exec(open('tests/conftest.py').read()); \
    from app.core.config import get_settings; from sqlalchemy.engine import make_url; \
    u=make_url(get_settings().database_url); print(u.host,u.port,u.database)"
  # → 127.0.0.1 5433 motostock_test
  # b) con .env cargado → BASE PRINCIPAL
  (set -a; . ../.env; set +a; uv run python -c "...mismo código...")
  # → 127.0.0.1 5432 motostock
  ```
  El escenario b) es realista: la extensión Python de VS Code carga
  `${workspaceFolder}/.env` por defecto al ejecutar pruebas y terminales, y el
  `.env` del proyecto está en la raíz del workspace. Los objetivos del Makefile sí
  son seguros: `backend-test-integration` sobrescribe con `TEST_DATABASE_URL` y,
  si esta falta, falla con `ValidationError` (comprobado con `ENV_FILE=/nonexistent`).
- **Impacto:** hoy es nulo (la única prueba de integración ejecuta `SELECT 1`). En
  la fase 1 las pruebas de upgrade/downgrade/re-upgrade y las fixtures borrarían o
  truncarían el esquema de la base principal local. Esto incumple AGENTS.md
  ("no usar herramientas destructivas fuera de base local de pruebas claramente
  identificada") y `08_seguridad_infra.md` ("DB separada para tests").
- **Corrección recomendada:**
  1. Las pruebas deben leer **solo** `TEST_DATABASE_URL` y asignarla de forma
     forzada (`os.environ["DATABASE_URL"] = ...`, no `setdefault`).
  2. Añadir en `conftest.py` una salvaguarda que aborte la sesión si la base no
     termina en `_test`, o si el puerto/host coincide con la base principal.
  3. Usar credenciales distintas para `db-test` (`POSTGRES_TEST_USER` y
     `POSTGRES_TEST_PASSWORD`).
  4. Crear el motor de forma perezosa (fábrica o dependencia FastAPI) en lugar de
     hacerlo al importar el módulo.
  5. Prueba de regresión: ejecutar pytest con `DATABASE_URL` apuntando a
     `:5432/motostock` y comprobar que la sesión aborta antes de conectarse.

### MEDIO

#### M1 — Pruebas que no detectan regresiones del comportamiento que dicen cubrir

- **Archivos:** `backend/tests/unit/test_health_failure.py:8,15-16`,
  `backend/tests/unit/test_health.py:14-20`, `backend/app/core/db.py:34-42`.
- **Descripción:**
  - `test_ready_falla_sin_base_de_datos` sustituye `check_database` por
    `lambda: False`, así que nunca ejecuta el camino real de excepción. Las
    aserciones `"59999" not in respuesta.text` y `"postgresql" not in respuesta.text`
    no pueden fallar, porque nada en la prueba produce esos textos.
  - La prueba de integración (que vive en `tests/unit/`) acepta cualquier base
    disponible y no comprueba que sea la de pruebas.
  - No existen `tests/integration/` ni `tests/e2e/` como indica
    `03_arquitectura.md`.
- **Evidencia reproducible (mutación en una copia, sin tocar el repo):** se
  sustituyó `return False` por `return True` en el `except` de `check_database`.
  ```text
  suite completa, BD de pruebas arriba:  3 passed
  suite completa, BD inalcanzable:       3 passed
  ```
  El mutante sobrevive en ambos casos. En cambio, la prueba de integración sin
  mutar sí falla si la base es inalcanzable (`1 failed`), así que solo detecta
  caídas del entorno, no del código. El "health check con BD no disponible" del
  informe de OpenCode solo se verificó manualmente con `curl`.
- **Impacto:** da una confianza falsa en el camino de error. Si este patrón
  (mockear la unidad bajo prueba) se repite en fases críticas (idempotencia,
  dinero, cursor), las pruebas no protegerán las invariantes.
- **Corrección recomendada:** añadir una prueba de integración que ejecute
  `check_database()` contra una URL inalcanzable real (puerto cerrado, con
  `connect_timeout`) y verifique `False` y el 503 sanitizado. Eliminar las
  aserciones vacuas o sustituirlas por otras que puedan fallar, por ejemplo que
  el cuerpo no contenga el host ni el usuario configurados. Mover las pruebas de
  integración a `tests/integration/`.

#### M2 — La separación de roles y credenciales de migración y runtime no está preparada

- **Archivos:** `backend/migrations/env.py:16-17`, `docker-compose.yml:46`,
  `.env.example:13-14`, `backend/app/core/config.py:23`.
- **Descripción:** `08_seguridad_infra.md` exige roles `motostock_migraciones` y
  `motostock_app` sin superusuario ni DDL en runtime, `MIGRATION_DATABASE_URL`
  solo para CLI/CI autorizado, y el esquema privado `motostock`. En la fase 0:
  - Alembic toma `settings.database_url`, la misma URL del runtime.
  - El backend en Compose se conecta con `POSTGRES_USER`, que es el
    **superusuario** del contenedor.
  - `alembic_version` se crea en `public` (comprobado en una base vacía: única
    tabla `public.alembic_version`), sin `version_table_schema`.
- **Evidencia:** lectura de código y ejecución de `alembic upgrade head` en una
  base vacía PostgreSQL 17.12 efímera.
- **Impacto:** si la fase 1 se construye sobre esta base, el runtime tendrá
  privilegios de DDL y `BYPASSRLS`, y las pruebas de privilegios por rol (AC-31)
  no serán significativas. No hay impacto inmediato porque no hay esquema.
- **Corrección recomendada (a cerrar al inicio de la fase 1):** añadir
  `MIGRATION_DATABASE_URL` a `Settings` y a `env.py`, con `DATABASE_URL` solo
  para el runtime; crear los roles en la primera migración o en un script de
  inicialización local documentado; configurar `version_table_schema="motostock"`
  e `include_schemas`. Prueba de regresión: el rol runtime no puede ejecutar
  `CREATE TABLE` ni `ALTER`.

#### M3 — Comandos documentados no reproducibles en una shell estándar

- **Archivos:** `Makefile:50-51,59`, `README.md:51,60`,
  `scripts/verificar_fase0.sh:18`, `desktop/README.md:9-10`.
- **Descripción:** Flutter se instaló en `~/.local/share/flutter` (ADR-0001,
  §Justificación), pero no está en el `PATH` y ni el README ni el Makefile lo
  indican.
- **Evidencia:**
  ```text
  $ make check
  ... 2 passed, 1 deselected
  cd desktop && flutter analyze && flutter test
  /bin/bash: línea 1: flutter: orden no encontrada
  make: *** [Makefile:51: desktop-check] Error 127
  ```
  `scripts/diagnostico.sh` también reporta `flutter AUSENTE`.
- **Impacto:** el criterio de salida "README comandos" no se cumple en una
  sesión nueva, y otro desarrollador o un agente no puede reproducir la
  verificación de la fase 0 sin conocer este detalle.
- **Corrección recomendada:** añadir al Makefile una variable `FLUTTER ?= flutter`
  que se pueda sobrescribir (`make check FLUTTER=~/.local/share/flutter/bin/flutter`)
  o documentar la exportación de `PATH` en el README. Actualizar
  `diagnostico.sh` para buscar también esa ruta.

### BAJO

#### B1 — Configuración que falla en abierto y está poco tipada

- **Archivos:** `backend/app/main.py:16`, `backend/app/core/config.py:17,23`.
- **Descripción:** `es_produccion = settings.app_env.lower() == "production"`.
  Cualquier variante (`prod`, `produccion`, `" production"`) deja `/docs` y
  `/openapi.json` expuestos. `database_url` acepta cualquier cadena, incluido
  SQLite.
- **Evidencia:** con `APP_ENV` = `prod`, `produccion` y `" production"`, se obtuvo
  `docs_url=/docs` y `openapi_url=/openapi.json`. Con `production` y
  `PRODUCTION`, ambos son `None`.
- **Impacto:** exposición de la documentación de la API en producción por un
  error tipográfico. No contiene secretos, pero amplía la superficie.
- **Corrección:** `app_env: Literal["local", "test", "production"]` (falla al
  arrancar ante valores desconocidos) y `database_url: PostgresDsn`, restringido a
  `postgresql+psycopg`.

#### B2 — Logging no configurado; `LOG_LEVEL` se ignora

- **Archivos:** `backend/app/core/config.py:20`, `backend/app/core/db.py:40`,
  `backend/app/main.py`.
- **Descripción:** no hay configuración de logging. `log_level` no se usa en
  ningún sitio, y el campo `extra={"error_tipo": ...}` se pierde porque ningún
  formateador lo emite.
- **Evidencia:** el log del contenedor con la base caída muestra solo
  `base_datos_no_disponible`, sin el tipo de error.
- **Impacto:** incumple de forma incipiente RNF-23 y la regla "logs
  estructurados" de AGENTS.md, y empeora el diagnóstico.
- **Corrección:** configurar logging JSON en el arranque, con nivel tomado de
  `LOG_LEVEL`. Lo de `request_id` corresponde a la fase 2.

#### B3 — Endpoints de salud sin `response_model` ni esquema de error

- **Archivo:** `backend/app/core/health.py:18-29`.
- **Descripción:** `ready()` devuelve `Any`. En el OpenAPI exportado, el 200 de
  `/health/ready` tiene esquema vacío y el 503 no tiene esquema.
  `05_api_rest.md` pide "schema Pydantic, response_model, errores documentados"
  para cada endpoint.
- **Impacto:** contrato incompleto. Los clientes no pueden generar DTOs fiables
  para la salud.
- **Corrección:** modelos `SaludRespuesta` y `PreparacionRespuesta`, y
  `responses={503: {"model": PreparacionRespuesta}}`. Decidir en una ADR si el 503
  de salud usa el sobre uniforme `{"error": {...}}` o queda como excepción
  documentada.

#### B4 — Imágenes base y acciones de CI con etiquetas flotantes

- **Archivos:** `backend/Dockerfile:1,10`, `docker-compose.yml:5,22`,
  `.github/workflows/backend.yml:26`, `.github/workflows/desktop.yml:53`, todos
  los `uses:` de `.github/workflows/*.yml`.
- **Descripción:**
  - `python:3.13-slim` y `postgres:17-alpine` no están fijadas a una versión de
    parche ni a un digest. La imagen construida usa Python **3.13.18**, mientras
    que el ADR declara 3.13.16.
  - `windows-latest` es flotante.
  - Las acciones (`actions/checkout@v4`, `gitleaks/gitleaks-action@v2`, etc.)
    están fijadas por etiqueta, no por SHA.
  - La imagen final conserva `pip` y `uv`, que no se necesitan en runtime, y pesa
    451 MB (una sola etapa).
- **Evidencia:** `python --version` dentro de la imagen construida con
  `--no-cache` devuelve 3.13.18.
- **Impacto:** builds no reproducibles bit a bit y riesgo de cadena de
  suministro en CI.
- **Corrección:** fijar las imágenes a `python:3.13.x-slim@sha256:...` y
  `postgres:17.12-alpine@sha256:...`, los runners a `windows-2025` o al runner
  vigente, y las acciones por SHA con comentario de versión. Usar un Dockerfile
  multietapa sin `uv`/`pip` en la etapa final.

#### B5 — Lockfiles no exigidos en todos los caminos

- **Archivos:** `.github/workflows/desktop.yml:37,66`,
  `mobile/gradle/wrapper/gradle-wrapper.properties:3`.
- **Descripción:**
  - El CI de escritorio ejecuta `flutter pub get` sin `--enforce-lockfile`, así
    que un `pubspec.yaml` modificado podría resolver silenciosamente otras
    versiones.
  - El wrapper de Gradle no tiene `distributionSha256Sum`.
  - No hay bloqueo ni verificación de dependencias transitivas de Gradle
    (`gradle.lockfile` o `verification-metadata.xml`).
  - Backend (`uv sync --frozen`, con hashes) y `pubspec.lock` (sha256) sí son
    reproducibles.
- **Evidencia:** el jar del wrapper coincide con el SHA-256 oficial
  (`497c8c2a…94a9c7`). El SHA-256 oficial de `gradle-9.6.0-bin.zip` es
  `bbaeb2fe…529a01`, pero no está declarado en el proyecto.
- **Corrección:** usar `flutter pub get --enforce-lockfile` en CI, añadir
  `distributionSha256Sum=bbaeb2fef8710818cf0e261201dab964c572f92b942812df0c3620d62a529a01`
  y valorar la verificación de dependencias de Gradle cuando entren Room,
  CameraX y ML Kit.

#### B6 — Detalles de infraestructura local

- **Archivos:** `docker-compose.yml:10,27`, `Makefile:28-33`, `.env` (permisos).
- **Descripción:**
  - Si falta `.env`, Compose usa una contraseña por defecto fija y conocida (no
    se reproduce aquí).
  - `.env` tiene permisos `644`, legible por otros usuarios locales.
  - El bucle de espera de `backend-test-integration` no falla si la base nunca
    queda lista, y usa `POSTGRES_USER` antes de cargar `.env`.
  - `.env.example` usa una contraseña distinta de la que asume por defecto
    `conftest.py`, así que `uv run pytest` directo tras
    `cp .env.example .env` falla al autenticar.
- **Impacto:** bajo, porque todo está ligado a `127.0.0.1`. Son riesgos de
  reproducibilidad y de higiene.
- **Corrección:** usar `${POSTGRES_PASSWORD:?definir en .env}` en Compose,
  `chmod 600 .env` documentado, hacer que el bucle de espera termine con error y
  unificar el valor de la URL de pruebas (resuelto también con A1).

#### B7 — Inexactitudes en el informe y en los documentos de estado

- **Archivos:** `docs/estado_implementacion.md:97,113-115,128`,
  `docs/decisiones/ADR-0001-versiones-fase-0.md:16,72-73`, `README.md:51,65`,
  `desktop/README.md:9-10`.
- **Descripción:**
  1. `gtk3-devel` se declara ausente, pero `rpm -q --last` muestra
     `gtk3-devel-3.24.52` instalado el **2026-12-03** y `pkgconf-pkg-config` el
     2026-11-09. El propio `diagnostico.sh` imprime `3.24.52` para `gtk+-3.0`.
  2. `estado_implementacion.md:97` menciona "AC-01…AC-53", pero la matriz tiene
     **35** criterios (AC-01…AC-35).
  3. `clang`, `cmake` y `ninja-build` se instalaron el 2026-12-07 a las 15:52,
     5 minutos después del commit (15:47). En el momento del commit la
     afirmación era correcta, pero hoy los documentos están desactualizados: el
     build Linux ya funciona (§4.2).
- **Impacto:** reduce la fiabilidad del informe como evidencia. No afecta al
  código.
- **Corrección:** corregir los tres puntos y registrar el build Linux como
  verificado.

### INFORMATIVO

- **I1 — Versiones publicadas el mismo día en que se fijaron.** `uvicorn 0.56.0`
  y `httpx2 2.18.1` se subieron a PyPI el 2026-12-07, el mismo día del commit.
  Son legítimas y no están retiradas, pero no tuvieron período de maduración.
  Recomiendo una política de espera mínima (p. ej., 7 días) salvo parches de
  seguridad.
- **I2 — Android sin pruebas unitarias.** `:app:testDebugUnitTest` da
  `NO-SOURCE`, así que el paso de CI no prueba nada. Es aceptable en la fase 0.
  El paquete es `com.motostock.mobile` en lugar de la raíz `com/motostock/` de
  `03_arquitectura.md`; conviene decidirlo antes de la fase 5.
- **I3 — CI no ejecutado en GitHub** (no hay remoto, correcto). Hipótesis no
  verificada: `gitleaks-action@v2` con `permissions: contents: read` podría
  necesitar `pull-requests: read` para listar commits de PR en repositorios
  privados. Hay que comprobarlo en la primera ejecución real.
- **I4 — `/health/ready` sin autenticación abre una conexión a la base en cada
  petición.** Valorar caché corta o rate limit antes de producción (fase 10).
- **I5 — Endurecimiento de contenedores pendiente:** `cap_drop: [ALL]`,
  `read_only`, `security_opt: no-new-privileges`. El usuario no root (uid 10001)
  y `/app` no escribible ya están bien.
- **I6 — El CI backend no construye la imagen Docker.** No es obligatorio según
  `08_seguridad_infra.md`, pero cubriría el `Dockerfile`.
- **I7 — `README.md` tiene un "Anexo de implementación" añadido** después de la
  línea base. Está permitido por `prompts/01_opencode.md` ("anotaciones
  explícitas"). Los conteos normativos siguen intactos: 53 RF, 26 RNF, 91 filas
  RN (90 activas + RN-25 retirada), 25 tablas, 35 AC.
- **I8 — Puntos positivos verificados:** `allowBackup="false"` en Android;
  `.env`, `local.properties` y los artefactos de build están ignorados y nunca
  se rastrearon; `alembic.ini` no contiene URL; el error de base de datos no
  filtra el host ni las credenciales; `connect_timeout=3` acota `/ready` a unos
  3 s ante un host que no responde.

---

## 4. Resultados reales de las pruebas

Todas las ejecuciones son del 2026-12-07 en el equipo descrito. "OK" significa
que ejecuté el comando y observé el resultado indicado.

### 4.1 Verificación de versiones contra fuentes oficiales

| Componente | Fijado | Verificación | Resultado |
|---|---|---|---|
| Python | 3.13 (`>=3.13,<3.14`), local 3.13.16 | `uv`; clasificadores PyPI de las dependencias | OK. `argon2-cffi 25.1.0` declara 3.8–3.14, no 3.15, así que la justificación del ADR es correcta |
| FastAPI / Starlette | 0.165.2 / 1.10.0 | PyPI JSON | OK, existen; 0.165.2 es la última |
| SQLAlchemy / Alembic / psycopg | 2.1.10 / 1.20.1 / 3.3.9 | PyPI JSON | OK, ninguna retirada (*yanked*) |
| Uvicorn / pydantic / pydantic-settings | 0.56.0 / 2.14.4 / 2.16.4 | PyPI JSON | OK (ver I1) |
| PostgreSQL | 17.12 (`postgres:17-alpine`) | `postgres --version`; docs Supabase | OK. Supabase documenta proyectos con Postgres 17 |
| Flutter / Dart | 3.50.2 / 3.14.2 | `releases_linux.json` oficial | OK. Es la estable vigente (2026-12-05), hash `7ba05ddf9b`, igual que `.metadata` |
| AGP | 9.5.3 | `maven-metadata.xml` de Google Maven | OK |
| Gradle / JDK / build-tools | 9.6.0 / 17 / 36.0.0 | notas oficiales de AGP 9.5.0 | OK. Mínimos exactos: Gradle 9.6.0, JDK 17, build-tools 36.0.0; API máxima 37 |
| Kotlin / plugin Compose | 2.4.21 | Maven Central | OK |
| Compose BOM | 2026.12.00 | Google Maven | OK |
| AndroidX core / lifecycle / activity | 1.19.1 / 2.11.1 / 1.13.0 | Google Maven (POM HTTP 200) | OK |
| Android SDK | compileSdk 37.2, target 37, min 26 | `package.xml` local (`platforms;android-37.2`), `aapt2 dump badging` | OK. El ID de paquete del CI es correcto |
| `material_ui` | ^1.1.0 → lock 1.12.0 | API de pub.dev | OK. Editor `flutter.dev`, última versión |
| Wrapper Gradle | jar | SHA-256 oficial | OK, coincide |

### 4.2 Comprobaciones ejecutadas

| Comprobación | Comando | Resultado real |
|---|---|---|
| Lockfile backend | `uv sync --frozen --check`; `uv lock --check` | OK, sin cambios (47 paquetes) |
| Ruff | `uv run ruff check app tests ../scripts` | OK, `All checks passed!` |
| Formato | `uv run ruff format --check app tests` | OK, 11 archivos ya formateados |
| Mypy | `uv run mypy app tests` | OK, sin errores en 11 archivos |
| Mypy estricto (extra) | `uv run mypy --strict app` | OK, sin errores en 8 archivos |
| Pytest unitario | `env -u DATABASE_URL uv run pytest -m "not integration" -v` | **2 passed, 1 deselected** |
| Pytest integración (PostgreSQL 17 real, 5433) | `make backend-test-integration` | **3 passed** |
| Pytest como en CI, sobre PostgreSQL 17.12 efímero vacío | `APP_ENV=test uv run pytest -q` | **3 passed** |
| Pytest integración con base inalcanzable (negativo) | `DATABASE_URL=...:59999 uv run pytest -m integration` | **1 failed**, como se esperaba |
| Mutación de `check_database` | copia en el scratchpad, `return True` en el `except` | **3 passed**: el mutante sobrevive (M1) |
| `.env` sin `TEST_DATABASE_URL` | `make backend-test-integration ENV_FILE=/nonexistent` | falla de forma segura (`ValidationError`) |
| Aislamiento de la base de pruebas | resolución de la URL efectiva | con `.env` cargado → `5432/motostock` (A1) |
| Alembic sobre base vacía | `upgrade head` → `current` → `downgrade base` → `upgrade head` → `check` | OK, sin revisiones; `No new upgrade operations detected`; SQL offline `BEGIN; COMMIT;`; única tabla `public.alembic_version` |
| Build Docker | `docker build --no-cache -t motostock-backend:auditoria backend/` | OK en 31 s; usuario `motostock` (uid 10001); `/app` no escribible; 451 MB; Python 3.13.18 |
| Salud con base disponible | contenedor de auditoría contra PG efímero | `live` 200 `{"estado":"ok"}`; `ready` 200 `{"estado":"listo","base_datos":"ok"}` |
| Salud con base no disponible | contenedor de auditoría con base inalcanzable | `live` 200; `ready` **503** `{"estado":"no_listo","base_datos":"no_disponible"}`, sin filtrar host ni credenciales |
| Healthcheck de Compose con base caída | mismo comando del `healthcheck`, ejecutado en el contenedor | código de salida 1, se marcaría `unhealthy` |
| Servicio Compose existente | `curl :8000/api/v1/health/ready`; `docker inspect` | 200, `healthy` |
| Tiempo de `/ready` ante un host que no responde | TestClient contra `10.255.255.1` | 503 en 3,0 s |
| `APP_ENV` | variantes `production`/`PRODUCTION`/`prod`/`produccion`/`" production"` | documentación expuesta en las 3 últimas (B1) |
| OpenAPI | regenerado en el scratchpad y comparado con `contracts/openapi.json` | idéntico, sin deriva; 2 rutas de salud |
| `contracts/ejemplos.json` | `python3 -m json.tool` | JSON válido |
| Flutter dependencias | `flutter pub get --enforce-lockfile` | OK; lockfile sin cambios |
| Flutter analyze | `flutter analyze` | OK, `No issues found!` |
| Formato Dart | `dart format --set-exit-if-changed lib test` | OK, 0 cambios |
| Flutter test | `flutter test` | **1 passed** |
| Flutter build Linux | `flutter build linux --debug` | **OK** en 19 s; ELF x86-64 en `build/linux/x64/debug/bundle/`. El toolchain C++ está instalado desde las 15:52 |
| Android | `./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon --rerun-tasks` | **BUILD SUCCESSFUL**, 40 tareas ejecutadas (sin caché); pruebas unitarias `NO-SOURCE` (0 pruebas); APK 13 MB, `com.motostock.mobile`, target/compile 37 |
| Workflows | parseo YAML de los 4 workflows y de `docker-compose.yml`; `docker compose config --quiet` | OK. Pasos de backend, escritorio Linux y Android reproducidos localmente con los mismos comandos |
| Secretos | revisión manual (`git grep` de patrones de claves, tokens, JWT y URLs con credenciales; historial completo de nombres de archivo) | solo contraseñas de marcador local/CI; ningún archivo sensible rastreado alguna vez; sin referencias a ASEPENT fuera de la especificación |
| `make check` | `make check` en una shell estándar | **falla**: `flutter: orden no encontrada` (M3) |

**Conteo real de pruebas automatizadas del proyecto:** backend 3 (2 unitarias y
1 de integración), Flutter 1 y Android 0. Todas pasan. Coincide con lo que
declara OpenCode.

---

## 5. Problemas de arquitectura o mantenibilidad

- **Efectos secundarios al importar** (`app/core/db.py:12-21`,
  `app/main.py:15-16`): la configuración y el motor se crean al importar los
  módulos. Esto complica aislar las pruebas (A1), sobrescribir la configuración y
  exportar el OpenAPI sin `DATABASE_URL`. Recomiendo crearlos de forma perezosa
  con `Depends`/`lifespan` antes de añadir sesiones transaccionales en la fase 1.
- **Estructura de pruebas:** falta la separación `tests/{unit,integration,e2e}`
  prevista en la arquitectura (M1).
- **Roles y esquema:** la base de Alembic no anticipa el esquema `motostock` ni
  la URL de migración separada (M2).
- **Contrato:** los endpoints de salud no tienen modelos Pydantic (B3). El
  patrón debe corregirse ahora para que no se replique en la fase 2.
- En lo demás, el código es mínimo, tipado (incluso pasa `mypy --strict`), sin
  abstracciones vacías y con nombres en español, como pide AGENTS.md.

---

## 6. Riesgos de seguridad

| Riesgo | Gravedad | Estado |
|---|---|---|
| Pruebas destructivas futuras contra la base principal | ALTO | A1, pendiente |
| Runtime con superusuario de PostgreSQL / migraciones con la credencial del runtime | MEDIO | M2, a resolver al iniciar la fase 1 |
| Documentación de la API expuesta en producción por un `APP_ENV` mal escrito | BAJO | B1 |
| Cadena de suministro: acciones por etiqueta, imágenes flotantes, versiones del mismo día | BAJO / INFO | B4, I1 |
| Contraseña por defecto de Compose y `.env` con permisos 644 | BAJO | B6, solo afecta a loopback |
| Secretos en el repositorio o el historial | — | No encontrados |
| Puertos expuestos | — | Correcto: 5432, 5433 y 8000 ligados a `127.0.0.1` |
| Contenedor backend como root | — | Correcto: uid 10001, código no escribible |
| Filtrado de información en errores de salud | — | Correcto: solo el tipo de excepción, sin detalles |
| Backup en Android | — | Correcto: `allowBackup="false"` |

---

## 7. Limitaciones de la auditoría

- **Build Windows:** no ejecutado (requiere un runner o equipo Windows). El
  workflow `desktop.yml` lo define, pero no se ha comprobado.
- **Workflows en GitHub:** no ejecutados porque no hay remoto y el usuario no
  autorizó crearlo. Solo se validó la sintaxis y se reprodujeron los comandos
  localmente. `act` no está instalado.
- **Validación formal del OpenAPI:** el entorno bloqueó la descarga de
  `openapi-spec-validator` mediante `uvx`. Solo se verificó que el documento
  regenerado es idéntico al versionado y que es JSON válido con
  `openapi: 3.1.0`.
- **Escaneo de secretos con gitleaks:** gitleaks no está instalado; el escaneo
  fue manual por patrones, sobre el árbol y los nombres de archivo del historial
  (un solo commit).
- **Dispositivo Android físico:** no probado; solo se compiló el APK.
- **Ejecución de la app de escritorio:** solo se construyó el bundle; no se
  lanzó la ventana GTK.
- **Efectos colaterales de la auditoría:** se regeneraron artefactos ignorados
  por Git (`desktop/build/`, `mobile/app/build/`, `desktop/.dart_tool/`). Se
  usaron un contenedor `postgres:17-alpine` efímero (`--rm`, tmpfs, puerto
  55432) y una imagen `motostock-backend:auditoria`; ambos se eliminaron al
  terminar. Los contenedores `motostock-*` y el volumen `motostock_motostock_db`
  no se tocaron. `git status` quedó limpio.

---

## 8. Correcciones recomendadas (por prioridad)

| # | Hallazgo | Acción | Prueba de regresión |
|---|---|---|---|
| 1 | A1 | `conftest.py` fuerza `TEST_DATABASE_URL` y aborta si la base no es `*_test`; credenciales separadas para `db-test`; motor perezoso | pytest con `DATABASE_URL` apuntando a la base principal aborta sin conectarse |
| 2 | M1 | prueba real de `check_database` contra un puerto cerrado; quitar aserciones vacuas; crear `tests/integration/` | el mutante `return True` debe hacer fallar la suite |
| 3 | M3 | variable `FLUTTER` en el Makefile o documentar `PATH`; `diagnostico.sh` busca en `~/.local/share/flutter` | `make check` en una shell nueva termina con 0 |
| 4 | M2 | `MIGRATION_DATABASE_URL`, roles `motostock_app`/`motostock_migraciones`, esquema `motostock` para `alembic_version` (primer paso de la fase 1) | el rol runtime no puede ejecutar DDL |
| 5 | B1 | `Literal` para `APP_ENV`, `PostgresDsn` para la URL | un `APP_ENV` desconocido impide arrancar |
| 6 | B3, B2 | modelos Pydantic de salud, regenerar OpenAPI; logging JSON con `LOG_LEVEL` | el OpenAPI contiene esquemas 200 y 503 |
| 7 | B4, B5 | fijar digests, runners y SHAs de acciones; `--enforce-lockfile`; `distributionSha256Sum` | CI reproducible |
| 8 | B6, B7 | higiene de Compose y Makefile; corregir los documentos de estado, el ADR y el README (gtk3, AC-35, build Linux ya verificado) | revisión documental |

Las correcciones 1 a 3 son pequeñas y bloquean la aprobación. La 4 puede
cerrarse como primera tarea de la fase 1, siempre que se registre así en
`estado_implementacion.md`. Las demás pueden programarse.

---

## 9. Dictamen final

**REQUIERE_CORRECCIONES**

**Justificación con evidencias:**

- **A favor de la base técnica:**
  - Todas las versiones existen y son compatibles según las fuentes oficiales
    (§4.1).
  - Lockfiles reproducibles (`uv sync --frozen --check`,
    `pub get --enforce-lockfile`, wrapper Gradle con SHA oficial).
  - Lint, tipado y pruebas verdes; Alembic, Docker (`--no-cache`), salud con
    base arriba y abajo, build Linux de Flutter y APK Android reproducidos de
    forma independiente (§4.2).
  - Sin secretos, sin recursos remotos y sin funcionalidad fuera de alcance.
- **Motivo del dictamen:**
  - Hay un hallazgo **ALTO** (A1) cuya corrección es requisito previo para la
    fase 1, que introducirá `alembic downgrade base` y fixtures destructivas. La
    evidencia es reproducible: con `.env` cargado, pytest resuelve
    `127.0.0.1:5432/motostock`.
  - Dos hallazgos **MEDIO** afectan directamente a los criterios de la fase 0:
    M1 (las pruebas no detectan un mutante en el único camino de error
    implementado) y M3 (`make check` del README falla con el código 127).

Cuando se apliquen y verifiquen las correcciones 1–3, y se registre la 4 como
primera tarea de la fase 1, la fase 0 estaría en condiciones de pasar a
**APROBADA_CON_OBSERVACIONES** en una reauditoría breve. Solo el propietario
aprueba el paso a la fase 1.
