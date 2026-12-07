# AGENTS.md — instrucciones para OpenCode y agentes de implementación

## Misión
Construir MotoStock v1.0 conforme a `README.md` y `docs/`, de forma incremental, local, verificable y sin sobreingeniería. No reabrir decisiones aprobadas ni introducir funcionalidades fuera del MVP.

## Lectura obligatoria antes de modificar archivos
1. `README.md`, `docs/01_alcance_requerimientos.md`, `docs/02_reglas_negocio.md`.
2. `docs/03_arquitectura.md`, `docs/04_modelo_datos.md`, `docs/07_sincronizacion.md`, `docs/08_seguridad_infra.md`.
3. `docs/05_api_rest.md`, `docs/06_websocket.md`, `docs/09_interfaces_documentos.md`, `docs/10_implementacion_pruebas.md`, `contracts/ejemplos.json`.
4. Si hay código, inspeccionar git status, estructura, migraciones, tests y decisiones previas. No eliminar ni revertir trabajo ajeno.

## Restricciones no negociables
- Un backend FastAPI modular; SQLAlchemy y Alembic; PostgreSQL local Docker; Flutter desktop Linux/Windows; Kotlin Android Compose/Room. Nada de microservicios, Redis o frameworks desktop alternativos sin ADR aprobada.
- API única; clientes no acceden a Supabase directamente ni contienen secretos de servidor. Autenticación propia con Argon2id; sesión revocable. No logs con tokens, contraseñas o PIN.
- Stock entero no negativo, cambios únicamente mediante movimientos. Ventas, pagos, movimientos, auditoría, recibo idempotente y cambios sincronizables en la misma transacción. No modificar registros comerciales confirmados destructivamente.
- Autoridad exclusiva: no permitir venta o mutación comercial si el permiso no corresponde al dispositivo y época. Móvil con permiso offline no puede perderlo automáticamente por timeout. La PC jamás confirma offline. No eliminar operaciones pendientes o conflictos.
- Misma operación reenviada con mismo ID/contenido produce un solo efecto; verificar recibo existente antes de fencing para reintentos válidos. No reusar ID para contenido diferente. Los eventos del escáner no venden ni ajustan stock por sí solos.
- No usar `float`/`double` para dinero: JSON y SQLite céntimos enteros; PostgreSQL NUMERIC y Python Decimal; Dart/Kotlin enteros con límites. Descuentos fijos; precios históricos y devoluciones con límites acumulados.
- No crear costos, ganancias, fotos, clientes, fiados, caja, facturación electrónica, pagos automáticos, lector físico o roles complejos. Comprobante PDF interno no tributario.
- No usar contraseñas de prueba en producción. No desplegar, crear proyectos remotos, ejecutar migraciones contra Supabase real, hacer push ni publicar releases sin autorización explícita. No usar herramientas destructivas fuera de base local de pruebas claramente identificada. No tocar ASEPENT u otro proyecto.
- No inventar resultados de tests ni evidencias; si no puedes correr una prueba, indica razón y comando pendiente. No marcar una fase completa con pruebas críticas fallidas.

## Método de trabajo
- Empieza por fase 0 del roadmap: diagnóstico de entorno y repositorio; registra `docs/estado_implementacion.md` y `docs/decisiones/` (ADR). Fija versiones compatibles comprobadas mediante documentación oficial y lockfiles; no fijar versiones de memoria. Usa Python soportado, JDK compatible, Flutter estable y versión PostgreSQL compatible con producción.
- Realiza una fase a la vez, crea pruebas unitarias e integración antes de pasar a la siguiente. El usuario decidirá cuándo continuar. No generes toda la app en un único cambio masivo.
- Los cambios de base se implementan con Alembic; no `create_all` en producción. Prueba upgrade desde vacío, downgrade cuando sea reversible y re-upgrade en DB local desechable. Revisa SQL generado y grants.
- Los contratos son versionados. Exporta OpenAPI real desde FastAPI y genera/valida DTOs de ambos clientes. Si hace falta un campo nuevo, documenta compatibilidad y ADR antes de cambiar contratos.
- Para cambios críticos de control, idempotencia, dinero, devoluciones y cursor, agrega pruebas de fallos, reintentos y concurrencia. No sustituyas PostgreSQL por SQLite en pruebas de transacciones del backend.
- Cada fase concluye con: resumen, archivos modificados, decisiones tomadas, comandos ejecutados, conteo real de pruebas, fallos/limitaciones, criterios de aceptación cumplidos/pendientes, siguiente fase recomendada. No aplicar cambios de producción automáticamente.

## Estilo
Código simple y modular, nombres de tablas/atributos JSON en español (rutas técnicas como auth/sync conservan el contrato), tipado explícito, mensajes UI en español, logs estructurados, migraciones reproducibles. Evitar clases vacías, adaptadores sin necesidad, mocks en el flujo real y pantallas que simulen éxito. Aplicar validaciones de servidor y de cliente, con tests de equivalencia entre Kotlin/Dart/Python.
