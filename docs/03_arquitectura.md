# 03 — Arquitectura y decisiones técnicas

## Topología

```mermaid
flowchart TD
  M[Android Kotlin / Compose] <--> L[(Room / SQLite + Outbox)]
  D[Flutter escritorio Linux / Windows] <-->|HTTPS / WSS| A[FastAPI monolito modular]
  M <-->|HTTPS / WSS| A
  A <-->|SQLAlchemy / TLS| P[(PostgreSQL / Supabase)]
  P --> B[Backup cifrado independiente]
  A -. solicitud de notificación .-> N[FCM propuesto]
  N -. notificación, no datos comerciales .-> M
```

Desktop opera online; móvil usa SQLite como fuente de UI, catálogo base sincronizado más mutaciones locales pendientes. FastAPI es autoridad del registro central. Control exclusivo de escrituras comerciales permite conservar consistencia incluso sin red. WS es transporte de notificaciones y escaneo, nunca confirmación de venta. REST es fuente de recuperación. Una instancia y un proceso de servidor al inicio; si escala a múltiples workers, diseñar distribución de eventos y presencia compartida antes de hacerlo.

## Stack
| Capa | Aprobado / implementación propuesta |
|---|---|
| Desktop | Flutter/Dart, widgets nativos, diseño inspirado en shadcn; MVVM + repositorios. Riverpod, Dio, go_router, web_socket_channel, almacenamiento seguro, PDF/printing como dependencias candidatas. |
| Android | Kotlin, Jetpack Compose Material 3, MVVM, Room, CameraX, ML Kit Barcode Scanning con modelo integrado offline, WorkManager; Retrofit/OkHttp, Hilt opcional. |
| Backend | Python FastAPI, SQLAlchemy 2 (preferir sesiones síncronas y endpoints sync para SQL bloqueante inicialmente, WS async sin llamadas DB bloqueantes), Pydantic, Alembic, Psycopg, Argon2id, pytest. |
| Persistencia | PostgreSQL local en Docker, Supabase producción; SQLite móvil. No Supabase Auth ni Realtime. |
| Infra | Render, GitHub privado monorepo, Docker, GitHub Actions; compilación Flutter Linux en Linux y Windows en runner Windows; APK desde Android SDK. |

Fijar versiones compatibles y lockfiles tras verificar SDK instalados y documentación. No asumir versión de Flutter, Python, JDK, Android API o PostgreSQL hasta diagnóstico. Usar versión de PostgreSQL local compatible con producción. El ejecutable Windows no es un único archivo autocontenido por defecto: empaquetar todos los artefactos runtime y probar en Windows limpio. No recurrir a React o CSS en Flutter. No diseñar un backend Go ni Node.

## Repositorio objetivo
```
MotoStock/
  AGENTS.md
  README.md
  docs/                    # especificación, ADR, estado de implementación
  contracts/               # ejemplos, OpenAPI exportado y schemas WS
  backend/
    app/
      main.py
      core/                 # config, db, seguridad, errores, reloj, transacciones
      modules/
        auth/               # cuenta, sesiones, reset administrativo
        products/           # catálogo, categorías y búsquedas
        barcodes/           # identificación y generación
        inventory/          # operaciones, conteos, Kardex
        sales/              # ventas, anulaciones y coordinación transaccional
        payments/           # cálculo, métodos y reembolsos
        returns/            # devoluciones y límites
        devices/            # registro, vinculación y control exclusivo
        scanner/            # sesión y eventos remotos
        sync/               # recibos, cursor, bootstrap, conflictos
        documents/          # PDF y etiquetas
        reports/            # resumen diario, Excel
        audit/
        settings/
      realtime/             # autenticación WS, router, conexión, dispatch
    migrations/            # Alembic, única fuente de migración PostgreSQL
    tests/{unit,integration,e2e}/
    pyproject.toml
    Dockerfile
  mobile/
    app/src/main/java/com/motostock/
      core/{network,database,security,websocket,navigation,designsystem}/
      data/{local,remote,repository}/
      domain/{model,usecase}/
      features/{auth,dashboard,products,inventory,scanner,pos,sales,returns,devices,sync,audit,settings}/
      workers/
    gradle/                # wrapper, catálogo de versiones
  desktop/
    lib/{core,shared,features}/
    lib/main.dart
    test/
    linux/
    windows/
    pubspec.yaml
  scripts/                 # bootstrap propietario, backup, restore, diagnósticos
  infra/                   # configuración Docker / Render sin secretos
  .github/workflows/       # backend, Android, Linux, Windows
  docker-compose.yml
  .env.example
  .gitignore
```

Backend por módulo: `models.py`, `schemas.py`, `repository.py`, `service.py`, `router.py`, `exceptions.py` cuando tengan una responsabilidad real. Router no ejecuta reglas complejas; servicio orquesta una unidad de trabajo; repositorio no hace commit independiente. Módulos comparten transacción/servicios, no llaman API HTTP entre sí. El dominio de dinero, inventario y permisos debe poder probarse sin UI. Dependencias acíclicas: core ← repositorios/servicios ← routers. `sales` coordina `payments`, `inventory`, `audit`, `sync`, no a la inversa. DTOs no exponen ORM/secretos. Mantener clientes con UI, estado y capa datos separados; no añadir abstracciones vacías.

## Decisiones de detalle propuestas para implementar y auditar
- D01: código interno `MS-<prefijo instalación>-<contador>` y venta `V-<prefijo>-<contador>`, prefijo aleatorio único reservado online, contador persistente y monotónico; ver datos. UUID independiente. Formato Code128 para barras internas. No reutilizar prefijos tras reinstalación.
- D02: total cero por descuento completo permitido solo con confirmación explícita; sin filas de pago positivas; no fiado. Si propietario desea prohibirlo, cambiar con ADR. Reparto de descuento en céntimos determinista, no cálculo de ganancias.
- D03: conflicto comercial bloquea nuevas mutaciones del dueño afectado hasta revisar; no autoajuste. Conservación del original y resolución auditada. Control no expira por TTL.
- D04: FCM candidato para solicitudes en background; requiere configuración autorizada, dispositivo compatible y permiso. App forzada a detener o permisos denegados: indicar no disponible; alternativa apertura manual. No prometer cámara remota silenciosa ni entrega inmediata. No enviar secretos ni códigos de productos por push.
- D05: una sola cuenta y dos instalaciones activas; recuperación de instalación perdida es proceso técnico explícito, no reasignación automática. El primer móvil recibe autoridad tras bootstrap; si PC es primera, puede recibir autoridad online inicial mientras móvil no tiene permiso.
- D06: categoría desactivable solo si no tiene productos activos; producto inactivo con existencias visibles en inventario pero no vendible. Proteger salida/ajuste de stock histórico y permitir reactivar. No eliminar físicamente.
- D07: formato de etiqueta A4 configurable (probar impresión real), alertas locales por cruce de umbral y agotamiento, no repetir notificaciones sin cambio.
- D08: sesión Android offline protegida; propuesta JWT acceso 15 min, refresh rotativo 30 días de inactividad online. Permiso offline es independiente; expiración no elimina datos ni autoriza nueva instalación. Revocación no llega a equipo desconectado: recuperación exige reconciliación.
- D09: mantener los 25 nombres de tabla previstos; enriquecer campos para transferencia, eventos, conflictos y cursor. Si una limitación comprobada requiere tabla adicional, justificar mediante ADR y migración, no esconderla.
- D10: un carrito en curso global por flujo normal; no transferencia automática. Desktop puede persistir técnicamente un único intento de confirmación y, opcionalmente, el carrito de recuperación, no varios borradores de negocio.
- D11: toda escritura comercial directa REST usa cabeceras `Idempotency-Key`, `X-Control-Version`; sync usa UUID y versión en cada sobre. Sesiones/pairing/transferencia tienen sus propios identificadores y reglas de reintento.
- D12: iniciar con PostgreSQL READ COMMITTED + bloqueo fila control común; bootstrap con snapshot consistente y pull por transacciones completas; no usar secuencia sola como orden de commit.

- D13: generación UUID del servidor adicional al contador de época para distinguir autorizaciones tras restauración. Cerrar contrato de generación/recuperación antes de fase 4.

## Referencias oficiales a verificar al implementar
- Flutter: https://docs.flutter.dev/platform-integration/desktop ; https://docs.flutter.dev/deployment/windows ; https://docs.flutter.dev/deployment/linux
- Android offline-first: https://developer.android.com/topic/architecture/data-layer/offline-first ; https://developer.android.com/develop/background-work/background-tasks ; https://developers.google.com/ml-kit/vision/barcode-scanning/android
- FastAPI: https://fastapi.tiangolo.com/ ; https://fastapi.tiangolo.com/advanced/websockets/
- SQLAlchemy: https://docs.sqlalchemy.org/ ; Alembic: https://alembic.sqlalchemy.org/
- PostgreSQL: https://www.postgresql.org/docs/current/ddl-constraints.html ; https://www.postgresql.org/docs/current/explicit-locking.html
- Supabase: https://supabase.com/changelog.md ; https://supabase.com/docs/guides/database/connecting-to-postgres ; https://supabase.com/docs/guides/api/securing-your-api
- Render: https://render.com/docs/websocket ; https://render.com/docs/free

Referencias para implementación; no se afirma que se hayan instalado o probado los SDK. Revisar changelogs y planes antes de provisionar producción.
