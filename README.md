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

- **Fase actual:** fases 0–9 implementadas y verificadas en local; fase 10
  (despliegue y backups) solo con autorización explícita. Detalle en
  [`docs/estado_implementacion.md`](docs/estado_implementacion.md).
- **Versiones fijadas:** [`docs/decisiones/ADR-0001-versiones-fase-0.md`](docs/decisiones/ADR-0001-versiones-fase-0.md).
- **Requisitos locales:** Python 3.13 vía `uv`, Docker + Compose, JDK 17,
  Android SDK y Flutter 3.50.2 para escritorio.
- **Comandos iniciales:**
  ```bash
  cp .env.example .env          # ajustar solo para desarrollo local
  make db-up                    # PostgreSQL 17 en 127.0.0.1:5432
  make backend-install          # uv sync --frozen
  make backend-migrate          # Alembic
  make backend-dev              # API en 127.0.0.1:8000
  make backend-test-integration # pytest contra PostgreSQL real de pruebas
  make check                    # ruff, mypy, pytest unitario, flutter analyze/test
  ```
- **Estado verificado (2026-12-08):** backend con 172 pruebas reales sobre
  PostgreSQL 17 `motostock_test`; escritorio con `flutter analyze` limpio,
  45 pruebas pasadas (2 e2e omitidas sin variables) y build Linux debug;
  Android con 114 pruebas JVM y el E2E real contra el backend, incluida la
  vinculación QR PC ↔ móvil; `contracts/openapi.json` con 64 rutas y 72
  operaciones.
- **Pendiente:** prueba en dispositivo Android físico (cámara, Keystore, PDF
  compartido, notificaciones y lector remoto), instalación/ejecución en un PC
  Windows de usuario, almacenamiento cifrado de tokens en Windows y fase 10
  (despliegue, backups). GitHub Actions ya compiló el bundle Release y pasó un
  smoke test del comando de instalación en un runner Windows; ver la sección de
  descarga inferior.

### Descarga de escritorio en Windows

Al publicar una versión como GitHub Release, puedes instalar el último paquete
estable desde PowerShell con un solo comando (sin permisos de administrador):

```powershell
irm https://raw.githubusercontent.com/herman87181/-MotoStock/master/scripts/instalar_windows.ps1 | iex
```

El script descarga el release público más reciente, valida su SHA-256, instala
los archivos bajo `%LOCALAPPDATA%` y crea un acceso directo en el menú Inicio.
La app de escritorio requiere conexión a una API FastAPI configurada; este
paquete no incluye ni despliega el backend. Para compilar y publicar un release,
consulta [desktop/README.md](desktop/README.md).
