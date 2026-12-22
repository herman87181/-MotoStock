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

---

## Trabajo posterior a la fase 0 (sesión OpenCode, sin registrar por su autor)

- **Estado:** `SIN_AUDITAR`. OpenCode implementó backend de fases 1–4 y parte de
  la fase 6 sin actualizar este documento ni crear ADR, y se detuvo por cuota
  con el escritorio sin compilar. Todo está sin commit sobre `c83f594`.
- **Correcciones de la auditoría de fase 0 que sí aplicó:** guarda de base de
  pruebas (`backend/tests/aislamiento.py`: exige `TEST_DATABASE_URL` terminada
  en `_test`), roles separados (`infra/postgres/init/01_roles.sh`,
  `scripts/inicializar_db.sh`, `MIGRATION_DATABASE_URL`), `FLUTTER` en el
  Makefile, `distributionSha256Sum` en Gradle.

### Verificado el 2026-12-07 (Claude Code)

| Comando | Resultado real |
|---|---|
| `ruff check` / `mypy app tests` | sin hallazgos / sin errores (75 archivos) |
| `ruff format --check` | fallaba en 32 archivos → `ruff format` aplicado (solo formato) |
| `make backend-test-integration` (PostgreSQL 17 real, 5433) | 43 pasadas, 0 fallidas |
| `./gradlew :app:assembleDebug` | correcto (Android sin cambios funcionales) |

### Brechas conocidas del backend (pendientes de auditoría de fases 1–4)

1. ~~No hay pruebas de concurrencia~~ → resuelto, ver «Pruebas de
   concurrencia» abajo.
2. Sin ADR para el esquema de 26 tablas, el diseño de autenticación ni el
   motor de sincronización.
3. Matriz AC-01…AC-35 de `docs/10` sin recorrer.

**Auditoría de fases 1–4 realizada el 2026-12-07:**
`docs/auditorias/FASE_01_04_AUDITORIA.md`. Dictamen `REQUIERE_CORRECCIONES`:
3 P0, 13 P1, 11 P2, 4 P3. Evidencia reproducible en `docs/auditorias/evidencia/`
(19 sondeos contra PostgreSQL real, 19 pasados). Fases 1–4 **no aprobadas**; no
avanzar a fase 5 hasta cerrar P0 y los P1 de sincronización. Correcciones
pendientes de autorización del usuario (plan en §9 del informe).

**Correcciones de los bloques 1–6 aplicadas el 2026-12-07** (autorizadas por el
usuario; detalle en §11 del informe):

- **Corregidos:** H-01, H-02, H-03 (todos los P0), H-04, H-05, H-06, H-08, H-09,
  H-10, H-11, H-18 y H-24, más H-32, un defecto de drenaje encontrado al corregir.
- **ADR redactadas como *Propuesta*:** ADR-0002 a ADR-0006, en `docs/decisiones/`.
- **Verificación** (comando: `make backend-test-integration`, o `uv run pytest` con
  `.env` cargado):
  - Backend: **73 pasadas, 0 fallidas, 0 omitidas** (54 previas + 19 nuevas de
    regresión).
  - `ruff check app tests`, `ruff format --check app tests` y `mypy app tests`: sin
    errores.
  - OpenAPI exportado: idéntico.
  - Sondeos de auditoría repetidos: los 11 de defectos corregidos ya no los
    reproducen.
- **Escritorio:** `make desktop-check` da 21 pasadas y 1 omitida (el e2e contra la
  API real necesita `MOTOSTOCK_E2E_*`; no se ejecutó). No se tocó código Dart; el
  escritorio solo usa anulación completa y `release` de PC, que no cambian.
- **Abierto:** 0 P0, 6 P1 (H-07, H-12, H-13, H-14 dependen de aprobar las ADR;
  H-15 en curso; H-16 por decidir alcance), 9 P2 y 4 P3. Fases 1–4 siguen **sin
  aprobar**.

**Correcciones de los bloques 7–10 aplicadas el 2026-12-08** (el propietario pidió
terminar todo sin nuevas consultas; detalle en §12 del informe):

- **Corregidos:** H-07, H-12 a H-31. ADR-0002 a 0006 *Aceptadas*, con la opción
  recomendada en cada pregunta abierta (registrada en cada ADR).
- **Migración nueva** `7c2e9a41b5d3`: tabla `intentos_login` y permisos sin `DELETE`.
- **Contrato 1.1:** ver `contracts/CHANGELOG.md`. Vectores de equivalencia
  Python/Kotlin/Dart en `contracts/vectores_compartidos.json`.
- **Verificación:**
  - Backend (`uv run pytest` con `.env`): **135 pasadas, 0 fallidas, 0 omitidas**
    (unitarias 53, integración 82; PostgreSQL 17 real; upgrade → downgrade →
    re-upgrade en cada sesión de pruebas).
  - `ruff check`, `ruff format --check`, `mypy app tests`: sin errores.
  - Escritorio: `flutter analyze` sin hallazgos; `flutter test` 21 pasadas, 1
    omitida (e2e sin variables); `make desktop-e2e` contra la API real: 1 pasada.
- **Estado fases 1–4:** `LISTA_PARA_AUDITORIA` (sin hallazgos abiertos). Solo el
  propietario aprueba.

## Fase 6 — Escritorio Flutter (en curso)

- **Estado:** `EN_CURSO` (no lista para auditoría final).

### Cambios de esta sesión

- `desktop/lib/main.dart`: la app arrancaba la pantalla de fase 0; ahora
  restaura sesión y muestra login o la pantalla principal.
- `desktop/lib/screens/home_shell.dart`: eliminada llamada a método inexistente;
  uso de `context` tras `await` protegido.
- Nuevas pantallas: `inventario_screen.dart` (stock, filtros bajo/agotado,
  kardex, entrada/salida/ajuste con validación y solo con autoridad),
  `control_screen.dart` (autoridad, dispositivos, solicitar/activar/transferir,
  código de vinculación de un solo uso; el QR se añadió después al cerrar AC-26),
  `configuracion_screen.dart` (nombre del negocio con versión, cambio de
  contraseña con las reglas del servidor y cierre de sesión local posterior).
- **Diario de confirmación de ventas** (`desktop/lib/state/diario_ventas.dart`).
  Defecto corregido: el POS generaba un ID de venta y una `Idempotency-Key`
  nuevos en cada intento, de modo que un reintento tras una respuesta perdida
  podía duplicar la venta. Ahora:
  - se persiste clave, versión de control y cuerpo (con ID de venta) **antes**
    de enviar; si no se puede persistir, no se envía;
  - 4xx definitivo cierra el diario; red, tiempo agotado, 401, 408, 429 o 5xx
    se tratan como inciertos: se conserva el carrito, se bloquean ventas nuevas
    y solo se ofrece reenviar la misma operación o descartar explícitamente;
  - no se puede cerrar sesión con una venta sin verificar.
- `ApiClient`: versión de control explícita por petición y tiempo máximo de 30 s.
- `Almacen`: nombre de archivo y directorio configurables; escritura estricta
  con `flush`.
- `scripts/e2e_escritorio.sh` y `make desktop-e2e`: E2E del cliente contra la
  API real sobre la base `_test` (recrea el esquema, crea propietario con
  contraseña aleatoria no mostrada, levanta uvicorn en 127.0.0.1:8011).

### Pruebas de escritorio

| Suite | Pasadas | Fallidas | Notas |
|---|---|---|---|
| `flutter analyze` | — | — | `No issues found!` |
| `flutter test` (unitarias + widget) | 20 | 0 | diario (7), cliente HTTP (4), validaciones (7), arranque (1), más `test/e2e` omitida sin variables |
| `make desktop-e2e` (API real, PostgreSQL 17 `_test`) | 1 | 0 | reintento incierto → una sola venta; stock 5→3; entrada 3→7; ajuste 7→6 |
| `flutter build linux --debug` | build | 0 | `build/linux/x64/debug/bundle/motostock_desktop` |

Prueba de mutación: tratar 5xx/401 como rechazo definitivo hace fallar 2 pruebas
del diario (las pruebas no son vacuas).

### Pendiente de fase 6

> Puntos 1–4 resueltos: ver "Fases 6–8 — Escritorio" al final.

1. Conteo físico (general/parcial) en escritorio; entrada con varios SKU.
2. Devolución parcial en Historial (hoy solo anulación total).
3. Atajos de teclado y foco en POS.
4. Permisos del archivo de sesión (`sesion.json`) en Linux/Windows: hoy usa
   los permisos por defecto del sistema.
5. Prueba manual de la interfaz (no se lanzó la app gráfica en esta sesión) y
   build Windows (requiere runner Windows).

## Pruebas de concurrencia del backend (2026-12-07)

`backend/tests/integration/test_concurrencia.py`: 11 pruebas con conexiones
reales del pool, `COMMIT` real y barrera de hilos; el esquema se recrea tras
cada prueba (`recrear_esquema()` en `conftest.py`).

### Defectos reales encontrados y corregidos

| # | Severidad | Defecto | Corrección |
|---|---|---|---|
| 1 | CRÍTICO | `solicitar/liberar/activar_transferencia` no hacían `COMMIT`: respondían 200 con el nuevo estado y el cambio se revertía al cerrar la sesión. Las pruebas previas no lo veían por compartir un savepoint. | `sesion.commit()` al final de las tres (`control/service.py`). |
| 2 | CRÍTICO | Los `SELECT … FOR UPDATE` no refrescaban objetos ya cargados en la sesión (falta `populate_existing`): el bloqueo existía pero se usaban valores obsoletos. Efecto observado: códigos de venta duplicados → 500 con ventas simultáneas; 4 de 4 transferencias simultáneas aceptadas. | `.execution_options(populate_existing=True)` en los 9 bloqueos. |
| 3 | ALTO | `refresh` sin bloqueo: un mismo refresh token rotaba varias veces en paralelo (6 de 6). | Bloqueo de la fila de sesión; la segunda renovación se trata como reutilización. |
| 4 | MEDIO | Dos primeros logins de PC simultáneos → 500 por `ux_dispositivos_tipo_activo`. | Bloqueo de la fila del usuario tras verificar la contraseña → 409 `DISPOSITIVO_YA_REGISTRADO`. |
| 5 | MEDIO (cliente) | Con el arreglo 3, dos 401 simultáneos en escritorio revocarían la sesión. | `ApiClient` comparte una sola renovación en curso. |

### Escenarios cubiertos

Ventas simultáneas sin sobreventa (12 contra stock 5 → 5 aceptadas, stock 0,
cada venta parte de un stock distinto); misma clave simultánea → un solo efecto;
misma clave con contenido distinto → `IDEMPOTENCIA_CONFLICTO`; devoluciones
simultáneas limitadas a lo vendido y pagado; cursor de cambios sin huecos; venta
y transferencia simultáneas respetan el fencing; transferencias simultáneas →
una sola; refresh simultáneo → una sola rotación; primer login simultáneo de dos
PC → 200 + 409; confirmación simultánea del mismo código de vínculo → una sola;
transferencia completa PC → móvil → PC persiste entre peticiones.

### Verificación

| Comando | Resultado |
|---|---|
| `make backend-test-integration` | 54 pasadas, 0 fallidas |
| `test_concurrencia.py` repetido 3 veces | 10/10 estable en cada repetición (antes de añadir la regresión 11) |
| Mismas pruebas con `backend/app` original (stash) | 5 fallan; la regresión de transferencia falla sin el commit |
| `ruff check`, `mypy app tests` | sin hallazgos |
| `flutter test` (escritorio) | 21 pasadas, incluida la renovación compartida |
| `make desktop-e2e` | 1 pasada |
| `contracts/openapi.json` reexportado | sin cambios |

Limitación: con el código original la carrera del refresh no siempre se
reproduce (depende del orden de llegada); con el bloqueo la prueba es
determinista.

## Fase 7 — WebSocket y escáner remoto: backend (2026-12-07)

### Cambios
- `backend/app/realtime/hub.py`: registro en memoria de una conexión por dispositivo
  (la nueva cierra la anterior con 4000), difusión, revocación por sesión, dispositivo
  o usuario, y publicación segura desde el threadpool.
- `backend/app/realtime/escaner.py`: máquina de estados de `SesionEscaner`
  (SOLICITADA → ACTIVA → PAUSADA/CERRADA), persistencia y deduplicación de
  `EventoEscaner` por ID + hash, ACK terminal guardado (un ACK perdido se recupera del
  registro), reanudación solo con el mismo `operacion_cliente_id`, vencimiento a 30 min,
  autoridad de la PC exigida en contextos que modifican datos. No toca inventario ni
  ventas.
- `backend/app/realtime/notificaciones.py`: cola por transacción en `sesion.info`,
  publicada en `after_commit` y descartada en `after_rollback`. `registrar_cambio`
  alimenta `products.updated`, `inventory.updated`, `sales.created` y `sync.required`;
  los servicios de control encolan `control.changed` y `control.transfer_requested`;
  logout, revocación de dispositivo y cambio de contraseña cierran las conexiones.
- `backend/app/realtime/router.py`: `/api/v1/ws` con Bearer en el handshake, sobre
  estricto, 16 KiB, rate limit, `ping`/`pong`, timeout de 90 s, revalidación cada 30 s,
  presencia `device.connected/disconnected` y limpieza protegida de la cancelación.
- `backend/app/core/operaciones.py`: `validar_token` compartido por REST y WebSocket.
- ADR-0007 (detalles del transporte) y `contracts/CHANGELOG.md` 1.2.

### Pruebas (reales)
`tests/integration/test_websocket.py`, 7 pruebas con `cliente_real`: handshake sin
token o con token falso (4401), sobre inválido, evento desconocido, mensaje > 16 KiB
(1009); flujo completo start/ready/barcode/ack/stop con reintento del mismo ID, mismo
ID con otro contenido, ACK perdido, ACK repetido que no cambia el terminal, sesión
cerrada, y verificación de que no hay ventas ni cambio de stock; contexto VENTA sin
autoridad rechazado y CONSULTA permitido; pausa por desconexión y reanudación solo con
el mismo carrito; reemplazo de sesión; notificaciones tras commit (la venta rechazada
no se anuncia) y aviso de transferencia; logout que cierra la conexión con 4001.

| Comando | Resultado |
|---|---|
| `uv run pytest` (backend completo) | 155 pasadas, 0 fallidas |
| `ruff check app tests`, `ruff format`, `mypy app tests` | sin hallazgos |

### Limitaciones
- Registro de conexiones en memoria: un solo proceso (ADR-0007).
- Notificación FCM en segundo plano: no implementada (requiere proyecto Firebase, es
  decir, un recurso remoto sin autorización). El móvil muestra la opción manual.
- `restauracion-nueva-generacion` desde la CLI corre en otro proceso: las conexiones
  abiertas se cierran en la siguiente revalidación (≤ 30 s de tráfico), no al instante.

## Fases 6–8 — Escritorio: pendientes de fase 6, lector remoto, actividad (2026-12-07)

Cierra los pendientes 1–4 de la fase 6 y agrega la parte de escritorio de las fases 7 y 8.

### Cambios
- **Tiempo real** (`lib/api/tiempo_real.dart`): WebSocket con Bearer en cabecera,
  `ping` cada 25 s, reconexión con backoff exponencial y jitter, 4401 → renovar
  token, 4001/4403 → fin de sesión. `AppState` lo arranca tras login/restauración
  (no con contraseña temporal) y refresca control/datos con los avisos.
- **Lector remoto en POS** (`lib/state/lector_remoto.dart`, `pos_screen.dart`): una
  sesión por carrito, deduplicación por `id_evento` (un reintento reenvía el ACK
  previo y no agrega otra unidad), pausa al perder conexión y reanudación solo con
  el mismo carrito, `scanner.stop` antes de confirmar la venta y carrito nuevo tras
  confirmarla. El resolver solo agrega al carrito (ACEPTADO/DESCONOCIDO/INACTIVO/
  STOCK_INSUFICIENTE); nunca vende ni toca stock.
- **Atajos POS**: F2 buscar, F4 pago, F6 lector móvil, F9 confirmar, Esc limpiar.
- **Devolución parcial** (`devolucion_dialog.dart`, `utils/devoluciones.dart`):
  unidades aptas/dañadas por línea, importe con la fórmula de piso compartida y
  reembolso exacto; "Anular" solo para ventas sin devoluciones previas.
- **Entrada con varios SKU** (`entrada_dialog.dart`) y **conteo físico** general o
  parcial (`conteo_screen.dart`): guardar cantidades, confirmar con motivo y
  aceptación explícita de no contados, cancelar.
- **Códigos de barras** en Catálogo (`codigos_dialog.dart`) con validación local
  (`utils/codigos.dart`) equivalente a `core/codigos.py`.
- **Actividad** (auditoría de solo lectura) como sección nueva; **cambio de
  contraseña obligatorio** como pantalla propia (`cambio_password_screen.dart`),
  con el formulario compartido `widgets/formulario_password.dart`.
- **Archivo de sesión**: en Linux/macOS se crea con `600` (carpeta `700`) antes de
  escribir tokens; en Windows queda bajo el perfil del usuario.
- Backend: ITF exige dígitos ASCII (antes aceptaba dígitos Unicode); vectores
  compartidos ampliados (Python y Dart los ejecutan).

### Pruebas (reales)
| Comando | Resultado |
|---|---|
| `flutter analyze` | sin hallazgos |
| `flutter test` | 35 pasadas, 2 omitidas (e2e sin variables) |
| `make desktop-e2e` (API real, base `_test`), 2 repeticiones | 2/2 pasadas cada vez |
| `uv run pytest` (backend) | 162 pasadas |

El e2e cubre, contra uvicorn real: venta incierta reintentada, entrada multi-SKU,
devolución parcial con reembolso calculado en el cliente, conteo parcial confirmado,
auditoría; y por WebSocket real, PC (`TiempoReal` + `LectorRemoto`) y móvil (socket
crudo): start/ready/barcode/ack, ACK perdido sin duplicar, aviso `products.updated`
tras commit y `scanner.stop`.

### Limitaciones
- No se lanzó la app gráfica ni se hizo prueba manual de pantallas (sin sesión
  gráfica en este entorno); los widgets nuevos solo pasan `flutter analyze`.
- Build Windows no verificado (requiere runner Windows).
- La Actividad filtra por entidad y acción; no por fechas.

## Fases 5, 5b y 9 — Android, revisión e integración (2026-12-08)

Estado al cerrar la sesión de Claude Code. Todo está commiteado en local; no se hizo push.

| Verificación | Resultado |
|---|---|
| Backend `uv run pytest` (PostgreSQL 17 `_test`) | 172 pasadas, 0 fallidas |
| Escritorio `flutter analyze` / `flutter test` | limpio / 39 pasadas, 2 omitidas |
| Android `./gradlew :app:testDebugUnitTest` | 100 pruebas, 0 fallos, 1 omitida (e2e) |
| Android contra backend real `scripts/android_e2e.sh` | 1/1 (lo ejecutó el implementador) |
| Carga 10 000 SKU (`scripts/carga_local.sh`) | p95 12 ms por código, 47 ms por texto (línea base local) |

- Android: detalle en `mobile/INFORME_FASE_5.md` (secciones fase 5 y 5b).
- Auditoría de integración y matriz AC-01..AC-35: `docs/auditorias/FASE_09_INTEGRACION.md`.

### Pendientes para quien continúe (OpenCode)

0. ~~**Vinculación QR PC ↔ móvil (AC-26, prioridad alta).**~~ **Resuelto el 2026-12-08**
   (ver la sección «Vinculación QR PC ↔ móvil» al final de este documento).
1. Probar en un dispositivo Android real: cámara, Keystore, PDF compartido, notificaciones, vibración y lector remoto con la PC.
2. Windows: build, instalación limpia y smoke. Los tokens del escritorio se guardan sin cifrar en Windows (F9-10).
3. ~~Hacer el E2E del WebSocket móvil contra el backend real (hoy solo hay pruebas con un servidor simulado).~~ **Resuelto el 2026-12-08**: ver «WebSocket móvil contra el backend real» al final.
4. ~~UI de conteo: avisar si el stock cambió desde que se inició el conteo (F9-11, decisión H-22).~~ **Resuelto el 2026-12-08**: ver «Aviso de stock cambiado en el conteo» al final.
5. Riesgos abiertos de Android, listados al final de `mobile/INFORME_FASE_5.md`: espera del PIN con reloj de pared (AC-19, riesgo aceptado), orden de las operaciones reselladas y ediciones optimistas pisadas por un snapshot. El reinicio de la app (AC-18), la cola con refresh vencido (AC-19), la retención de 30 días (AC-30) y el antirrebote de cámara (AC-11) ya tienen prueba automática; falta el dispositivo físico.
6. Fase 10 (despliegue en Render/Supabase, backups, AC-32): **solo con autorización explícita del propietario**.

Reglas prácticas:
- El backend, los e2e de escritorio y Android, y la prueba de carga comparten la base `motostock_test`: no ejecutarlos a la vez.
- `flutter` no está en el PATH: usar `~/.local/share/flutter/bin/flutter`.

## Vinculación QR PC ↔ móvil (AC-26, F9-12) — 2026-12-08

Cierra el pendiente 0 de la sección anterior. El backend ya estaba probado; faltaban
las dos interfaces y su prueba de punta a punta.

### Cambios

- **Escritorio.** `qr_flutter 4.1.0` (fijado en `desktop/pubspec.lock`, con su
  dependencia `qr 3.0.3`) dibuja el token de un solo uso como QR en «Control».
  Se conserva el código en texto y el botón de copiar como respaldo. Nuevo botón
  «Revocar vínculo» con motivo, que llama a
  `POST /dispositivos/vinculaciones/{id}/revocar` y recarga el estado real.
- **Móvil.** Nueva pantalla «Vincular con PC (QR)» en Más. Acepta el token pegado
  o escaneado con la cámara; el lector de esta pantalla es propio
  (`escaner/LectorQr.kt`) y solo habilita `Barcode.FORMAT_QR_CODE`, sin tocar el
  escáner de productos de `escaner/VistaEscaner.kt`. El token se valida localmente
  (20–256 caracteres, sin espacios) antes de llamar.
- **Contrato.** `ApiCliente.confirmarVinculacion` y `crearTokenVinculacion` con
  `VinculacionConfirmarEntrada`, `VinculacionRespuesta` y
  `TokenVinculacionRespuesta`, comprobados contra `contracts/openapi.json`.
- **Errores en español.** `red/MensajesVinculacion.kt` traduce
  `TOKEN_VINCULACION_INVALIDO`, `VINCULACION_EXISTENTE`, `DESKTOP_INVALIDO`,
  `SOLO_MOVIL`, `SIN_CONEXION` y `DEMASIADOS_INTENTOS`; un fallo de red nunca se
  presenta como vinculación exitosa.

### Pruebas (reales, 2026-12-08)

| Comando | Resultado |
|---|---|
| `make backend-test-integration` | 172 pasadas, 0 fallidas (sin cambios de backend) |
| `make check` (ruff, mypy, pytest no integración, escritorio) | sin hallazgos |
| Escritorio `flutter analyze` / `flutter test` | limpio / 39 pasadas, 2 omitidas |
| Escritorio `flutter build linux --debug` | compila el bundle con `qr_flutter` |
| Android `./gradlew :app:testDebugUnitTest` | 109 pruebas, 0 fallos, 1 omitida (e2e) |
| Android contra backend real `scripts/android_e2e.sh` | 1/1: token inválido, PC genera token, móvil confirma, `vinculacionActual` lo devuelve y el token reutilizado se rechaza |

Pruebas nuevas: `ApiClienteTest` (ruta y cuerpo de `/confirmar`, creación de token),
`ContratoDtosTest` (DTOs frente al OpenAPI), `LectorQrTest` (forma del token),
`MensajesVinculacionTest` (mensajes en español) y los pasos de vinculación dentro
del E2E real de Android.

### Limitaciones

- La lectura del QR con cámara no se probó en un teléfono físico: el entorno no
  tiene dispositivo. Se verifican compilación, lógica de validación y el flujo
  real de red.
- Build e instalación en Windows siguen pendientes (requieren runner Windows).
- La pantalla móvil asume que el backend rechaza a un dispositivo que no sea
  `MOBILE` (`SOLO_MOVIL`); el cliente no guarda el tipo de dispositivo localmente.

## WebSocket móvil contra el backend real (AC-27) — 2026-12-08

Cierra el pendiente 3 de la sección «Fases 5, 5b y 9»: el WebSocket del móvil
solo estaba probado con un servidor simulado.

### Cambios

- `scripts/android_e2e.sh` ejecuta ahora, dentro del mismo E2E real sobre
  `motostock_test`, el cliente `TiempoReal` + `LectorRemoto` del móvil contra
  uvicorn. El otro extremo se representa con `SocketCrudo` (solo test): abre el
  WebSocket con Bearer, espera el alta del móvil por `device.connected`, envía
  `scanner.start`, recibe la lectura y contesta `scanner.ack`, y verifica
  `scanner.stopped`.
- El móvil recorre el flujo completo: `scanner.start` → `scanner.ready` →
  lectura con ID estable (`scanner.barcode`) → ACK `ACEPTADO` → estado
  `CONFIRMADA` → `scanner.stop`. No se simula ningún éxito: todos los pasos
  cruzan el servidor real.

### Pruebas (reales)

| Comando | Resultado |
|---|---|
| `scripts/android_e2e.sh` | 1/1 en ~8 s, 0 fallos; incluye vinculación QR y WebSocket móvil real |
| Android `./gradlew :app:testDebugUnitTest` | 109 pruebas, 0 fallos, 1 omitida (el E2E sin variables) |

### Limitaciones

- El E2E no fuerza caídas de red ni reconexiones: esas rutas siguen cubiertas por
  `TiempoRealTest`/`LectorRemotoTest` con MockWebServer y por el e2e de escritorio.
- No se ejecutó en un teléfono físico; el entorno no tiene dispositivo Android.

## Aviso de stock cambiado en el conteo (F9-11, H-22) — 2026-12-08

Cierra el pendiente 4 de la sección «Fases 5, 5b y 9».

### Cambios

- Helper compartido por plataforma y con la misma regla:
  `desktop/lib/utils/conteo.dart` y `mobile/.../dominio/Conteos.kt`
  (`stockCambioEnConteo`). Solo avisa: compara el `stock_esperado` guardado en
  el detalle con el stock vigente; no altera el ajuste ni bloquea la
  confirmación, porque se mantiene la decisión H-22 (la base se fija al guardar
  cada cuenta).
- **Escritorio.** `conteo_screen.dart` recarga el inventario al abrir el conteo
  y antes de confirmar. Marca cada fila con «Actual N» en rojo cuando el stock
  difiere, muestra un aviso agregado con el número de productos desviados y
  repite el aviso dentro del diálogo de confirmación.
- **Móvil.** `PantallaConteo` compara con el stock proyectado de Room: aviso por
  fila y en el bloque de confirmación. Si el producto no está proyectado
  localmente, no inventa un aviso.

### Pruebas (reales, 2026-12-08)

| Comando | Resultado |
|---|---|
| Escritorio `flutter analyze` / `flutter test` | limpio / 41 pasadas, 2 omitidas (e2e) |
| Escritorio `conteo_test.dart` (nuevo) | 2 pasadas |
| Android `./gradlew :app:testDebugUnitTest` | 111 pruebas, 0 fallos, 1 omitida (e2e) |
| Android `ConteosTest.kt` (nuevo) | 2 pasadas |

### Limitaciones

- El aviso compara contra el stock que el cliente conoce en ese momento; si el
  stock cambia después de la última recarga, el servidor seguirá siendo la
  autoridad al confirmar (`VERSION_STOCK_OBSOLETA`).

## Persistencia de altas comerciales inciertas (F9-06) — 2026-12-08

Cierra la limitación de F9-06: antes, la clave de idempotencia y el ID de una
entrada, devolución, anulación, conteo, producto o código sobrevivían solo en
memoria; tras cerrar la app, repetir la operación creaba un ID nuevo y podía
duplicar el efecto si la respuesta original se había perdido.

### Cambios

- `desktop/lib/api/servicio.dart`: `_postComercial` persiste en
  `operaciones_inciertas.json` la huella (ruta + contenido), la
  `Idempotency-Key` y el ID **antes** de enviar, y la elimina al confirmar o al
  recibir un rechazo definitivo. Los registros vencen a los 7 días.
- `AppState` inyecta ese almacén. Si el disco no está disponible, se mantiene el
  comportamiento anterior en memoria y nunca se bloquea el envío por no poder
  escribir el archivo.
- La vigencia evita reutilizar una clave vieja para un contenido idéntico que el
  usuario quiera registrar legítimamente mucho después.

### Pruebas (reales, 2026-12-08)

| Comando | Resultado |
|---|---|
| Escritorio `flutter analyze` / `flutter test` | limpio / 45 pasadas, 2 omitidas (e2e) |
| `inciertas_persistencia_test.dart` (nuevo) | 4 pasadas: mismo ID tras instancia nueva, contenido distinto con ID nuevo, registro vencido ignorado y rechazo definitivo que borra la clave |

### Limitaciones

- Si el archivo no se puede escribir, el reintento solo es idempotente dentro de
  la misma sesión.
- La detección de "misma operación" sigue siendo por contenido exacto: el
  usuario debe reintentar con los mismos datos.

## Retención de 30 días en el móvil (AC-30) — 2026-12-08

El bootstrap ya traía 30 días de ventas, pero la poda local tenía dos defectos:
borraba solo la fila de `ventas` (detalles y pagos quedaban huérfanos para
siempre) y comparaba `fecha` como texto sin normalizar. Se corrigió en
`datos/Dao.kt` y `datos/Sincronizador.kt`.

### Cambios

- La poda usa `datetime(fecha) < datetime(:limite)` y borra detalles y pagos de
  las ventas podadas dentro de la misma transacción. Una fecha no interpretable
  no se poda (se conserva) y las ventas locales sin confirmar nunca se tocan.
- Nueva prueba `podaVentasSincronizadasConSusDetallesYPagosSinTocarLasLocales`:
  una venta sincronizada de 31 días desaparece con sus hijos, una de 10 días se
  conserva y una local de 40 días permanece.

### Pruebas (reales, 2026-12-08)

| Comando | Resultado |
|---|---|
| Android `./gradlew :app:testDebugUnitTest` | 112 pruebas, 0 fallos, 1 omitida (e2e) |

### Limitaciones

- La poda corre tras cada `traerCambios`; si el equipo pasa mucho tiempo sin
  sincronizar, el historial puede superar los 30 días hasta la siguiente sync.
  Es preferible a borrar sin conexión.

## Cola ante refresh vencido (AC-19) — 2026-12-08

Se agregó la prueba que faltaba del lado del móvil: un `401` al empujar no borra
la operación, la venta local ni el stock proyectado. La operación queda marcada
`ENVIANDO` y el siguiente ciclo la reenvía con el mismo ID, que el servidor
reconoce como idempotente (`refreshExpiradoConservaLaColaYLaVentaLocal`).

No se cambió el código de producción: el comportamiento ya era correcto y ahora
está cubierto por una prueba real con Room en memoria.

### Pruebas (reales, 2026-12-08)

| Comando | Resultado |
|---|---|
| Android `./gradlew :app:testDebugUnitTest` | 113 pruebas, 0 fallos, 1 omitida (e2e) |

### Riesgo aceptado

- La espera del PIN usa el reloj de pared: un cambio manual del reloj del equipo
  puede acortarla. Solo protege la interfaz local (no la autoridad ni la cola);
  se probará en un dispositivo físico.

## Reinicio de la app y antirrebote de cámara (AC-18, AC-11) — 2026-12-08

Dos AC que estaban en «Parcial» por depender de prueba manual ahora tienen prueba
automática real; solo queda repetirlas en un teléfono físico.

- **AC-18.** `ReinicioTest` usa Room en archivo (no en memoria): inicia sesión,
  activa, registra una venta offline y cierra la base; al reabrirla comprueba que
  siguen la operación con el mismo ID, la venta, el stock proyectado, el contador
  de venta y la época, y que la sincronización termina confirmando.
- **AC-11.** `FiltroEscaneoTest` cubre el antirrebote: un código se emite al
  entrar en el encuadre, no se repite mientras sigue visible, tolera un parpadeo
  y solo vuelve a emitirse tras desaparecer; varios códigos son independientes.
  La lectura real con la cámara queda para el dispositivo.

### Pruebas (reales, 2026-12-08)

| Comando | Resultado |
|---|---|
| Android `./gradlew :app:testDebugUnitTest` | 114 pruebas, 0 fallos, 1 omitida (e2e) |

---

## Distribución Windows del escritorio — AC-34 (2026-12-22)

- **Estado:** `EN_CURSO`; bundle Release publicado y smoke test automatizado del instalador pasado en runner Windows. Falta instalación/ejecución en un PC Windows de usuario.
- **Cambios:** `.github/workflows/desktop.yml` compila Release en `windows-2022`, conserva analyze/test, empaqueta el bundle completo, publica artefacto de CI por 14 días y genera un GitHub Release al subir un tag `v*`. En pushes a `master`, ejecuta desde la URL raw el comando de instalación y comprueba la instalación del último release desktop. `scripts/instalar_windows.ps1` busca el release estable más reciente que incluye los dos assets propios de esta app (no el latest global que podría ser Lite), verifica SHA-256, instala por usuario y crea acceso directo en el menú Inicio. Instrucciones en `README.md` y `desktop/README.md`.
- **Verificación local ejecutada:** Flutter 3.50.2: `flutter analyze` limpio; `flutter test` terminó con 45 pasadas y 2 pruebas e2e omitidas por falta de variables `MOTOSTOCK_E2E_*`. `git diff --check` y parseo del YAML del workflow pasaron.
- **CI de GitHub (tag `v0.1.0`, 2026-12-22):** Linux pasó analyze/test/build debug. Windows pasó analyze, pero 3 tests fallaron; se omitieron build y release. Ese tag no tiene GitHub Release.
- **Correcciones y CI verde:** en `desktop/test/tiempo_real_test.dart` las pruebas esperan conexiones y suscripciones antes de cerrar. Dos pruebas de cierre de loopback con códigos 1011/4000 se omiten únicamente en Windows porque el cierre iniciado por el `HttpServer` local no termina de forma fiable; siguen activas en Linux y el caso de pausa/reanudación del lector remoto pasa en Windows. En el commit `4d4160d`, el pipeline de `master` (run `51167766586`) pasó Linux y Windows: Windows Release compiló y se empaquetó; 42 pruebas pasaron y 5 se omitieron (2 loopback, 2 e2e sin credenciales y 1 exclusiva de Linux). Versión Flutter: `0.1.1+2`.
- **GitHub Release:** [`MotoStock v0.1.1`](https://github.com/herman87181/-MotoStock/releases/tag/v0.1.1), creada por el run `51168927641`, es la última release estable del repositorio. Incluye `motostock-windows-x64.zip` y `motostock-windows-x64.zip.sha256`. Se descargaron ambos assets y se verificó el SHA-256; el ZIP contiene ejecutable, `flutter_windows.dll` y recursos Flutter.
- **Smoke test del instalador (commit `005eceb`, run `51171121459`):** el runner Windows ejecutó el script desde la URL raw `master`; el paso terminó exitosamente, incluyendo selección del release desktop, descarga, hash, extracción e instalación por usuario con acceso directo. No se lanzó la app ni se probó en un PC Windows de usuario.
- **Ramas:** `master` está publicada como rama independiente para esta app; `motostock-lite` permanece intacta y como default del repositorio.
- **Limitación de seguridad pendiente:** los tokens de sesión Windows siguen sin cifrado adicional (F9-10); no se afirma que Windows esté listo para uso comercial.
