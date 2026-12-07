# MotoStock — especificación técnica v1.0

**Estado:** línea base de análisis aprobada; diseño técnico para implementar y verificar. Fecha: 7 de diciembre de 2026. No contiene una aplicación ya implementada, migraciones ejecutadas ni recursos de producción creados.

MotoStock es un sistema de inventario y punto de venta de repuestos de motocicletas para una tienda y un propietario. Android puede funcionar como POS independiente offline o como lector remoto para una PC; el escritorio Linux/Windows es online. Los dos comparten PostgreSQL a través de FastAPI.

## Cómo utilizar este paquete

1. Copiar el contenido a la raíz de una carpeta de proyecto o repositorio privado nuevo. Si ya existe código, no sobrescribirlo sin revisar diferencias.
2. Abrir la carpeta en OpenCode, leer `AGENTS.md` y pegar `prompts/01_opencode.md`. Trabajar en fases, con pruebas locales antes de avanzar. No usar credenciales de ASEPENT ni de otros proyectos.
3. Al terminar cada fase, revisar el informe y entregar `prompts/02_claude_auditoria.md` a Claude Code para revisión independiente.

## Índice normativo

| Archivo | Contenido |
|---|---|
| [01_alcance_requerimientos.md](docs/01_alcance_requerimientos.md) | 53 RF (48 MVP), 26 RNF y límites |
| [02_reglas_negocio.md](docs/02_reglas_negocio.md) | 90 reglas activas; RN-25 retirada |
| [03_arquitectura.md](docs/03_arquitectura.md) | Stack, módulos, decisiones y estructura |
| [04_modelo_datos.md](docs/04_modelo_datos.md) | 25 tablas, relaciones, tipos, índices y transacciones |
| [05_api_rest.md](docs/05_api_rest.md) | Contrato de rutas, errores, cuerpos y respuestas |
| [06_websocket.md](docs/06_websocket.md) | Protocolo del lector y notificaciones |
| [07_sincronizacion.md](docs/07_sincronizacion.md) | Outbox, cursor, idempotencia, autoridad y fallos |
| [08_seguridad_infra.md](docs/08_seguridad_infra.md) | Auth, PIN, Docker, despliegue, backups |
| [09_interfaces_documentos.md](docs/09_interfaces_documentos.md) | Pantallas, flujos, PDF, Excel, alertas |
| [10_implementacion_pruebas.md](docs/10_implementacion_pruebas.md) | Fases, matriz de aceptación, auditoría y entregables |
| [contracts/ejemplos.json](contracts/ejemplos.json) | Ejemplos JSON verificables de contratos críticos |

**Precedencia:** decisiones explícitas del propietario y reglas de negocio > requerimientos vigentes > invariantes de sincronización/seguridad > contratos y diseño > propuestas de bibliotecas. Ante contradicción, no improvisar: registrar una ADR y resolver antes de implementar la parte afectada. Las decisiones técnicas de detalle nuevas se señalan como propuestas de implementación en los documentos; se pueden validar localmente sin cambiar el alcance.

## Decisiones importantes

- Flutter/Dart desktop, no React, Tailwind CSS, shadcn/ui, Electron, Tauri ni Wails. Se conserva la estética shadcn mediante widgets Flutter. Android nativo Kotlin/Compose/Material 3.
- Una sola autoridad comercial a la vez. Si PC tiene control y ambos pierden internet, móvil no puede vender hasta transferencia segura; esta limitación fue aceptada. Si móvil conserva permiso offline, PC no puede tomarlo unilateralmente.
- Solo efectivo, Yape y Plin; pagos mixtos, descuentos fijos, sin verificación bancaria automática, clientes anónimos, sin fiado.
- Sin costos de adquisición ni ganancias, fotos, facturación electrónica, lector físico, caja, proveedores avanzados o roles de trabajadores en MVP.
- Infraestructura local primero; Render y Supabase solo con autorización posterior. No se asume que el plan gratuito sea adecuado.

La especificación sirve para arrancar, no certifica que el software cumpla las reglas. Los ejemplos y esquemas son de diseño; OpenCode deberá crear migraciones ejecutables, OpenAPI exhaustivo y pruebas reales. Véase el listado de decisiones de detalle de `03_arquitectura.md` y la matriz de pruebas.

---

## Anexo de implementación (fuera de la línea base)

Esta sección registra el avance real y no modifica la especificación anterior.

- **Fase actual:** 0 — `LISTA_PARA_AUDITORIA`. Detalle en
  [`docs/estado_implementacion.md`](docs/estado_implementacion.md).
- **Versiones fijadas:** [`docs/decisiones/ADR-0001-versiones-fase-0.md`](docs/decisiones/ADR-0001-versiones-fase-0.md).
- **Requisitos locales:** Python 3.13 vía `uv`, Docker + Compose, JDK 17,
  Android SDK; Flutter para escritorio (toolchain C++ pendiente de autorización).
- **Comandos iniciales:**
  ```bash
  cp .env.example .env          # ajustar solo para desarrollo local
  make db-up                    # PostgreSQL 17 en 127.0.0.1:5432
  make backend-install          # uv sync --frozen
  make backend-migrate          # Alembic (sin revisiones todavía)
  make backend-dev              # API en 127.0.0.1:8000
  make backend-test-integration # pytest contra PostgreSQL real
  make check                    # ruff, mypy, pytest unitario, flutter analyze/test
  ```
- **Estado verificado:** backend con 3 pruebas pasadas (1 de integración con
  PostgreSQL 17), Flutter con `analyze` limpio y 1 prueba, APK Android debug
  compilado, imagen Docker saludable y `contracts/openapi.json` exportado.
- **Pendiente:** build Linux de Flutter (faltan clang/cmake/ninja/gtk3-devel),
  build Windows (runner nativo), prueba en dispositivo Android físico y
  migraciones de negocio (fase 1).
