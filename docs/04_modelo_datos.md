# 04 — Modelo físico PostgreSQL y almacenamiento local

## Convenciones
Esquema privado `motostock`; UUID PK salvo singletons SMALLINT y cambios BIGINT; FK UUID excepto referencias al cursor/control. `TIMESTAMPTZ` UTC, mostrar America/Lima. `NUMERIC(12,2)` montos, cantidades INTEGER, versiones BIGINT positivas, estados TEXT/VARCHAR con CHECK, JSONB para auditoría y sobres técnicos. NOT NULL por defecto salvo `?`; timestamps de creación servidor por defecto `now()` cuando corresponda. No hard delete en históricos. FK `ON DELETE RESTRICT` por defecto. PK UUID asignado cliente/servidor según flujo. Todos los nombres en español. La tabla de versión Alembic no cuenta entre las 25 tablas de dominio/técnicas.

## Diagrama conceptual
```mermaid
erDiagram
 CATEGORIAS ||--o{ PRODUCTOS : agrupa
 PRODUCTOS ||--o{ CODIGOS_BARRAS : identifica
 OPERACIONES_INVENTARIO ||--o{ MOVIMIENTOS_INVENTARIO : contiene
 PRODUCTOS ||--o{ MOVIMIENTOS_INVENTARIO : afecta
 CONTEOS_INVENTARIO ||--o{ DETALLES_CONTEO : contiene
 PRODUCTOS ||--o{ DETALLES_CONTEO : cuenta
 VENTAS ||--|{ DETALLES_VENTA : contiene
 PRODUCTOS ||--o{ DETALLES_VENTA : vendido
 VENTAS ||--o{ PAGOS : recibe
 VENTAS ||--o{ DEVOLUCIONES : origen
 DEVOLUCIONES ||--|{ DETALLES_DEVOLUCION : contiene
 DETALLES_VENTA ||--o{ DETALLES_DEVOLUCION : limita
 DEVOLUCIONES ||--o{ REEMBOLSOS : registra
 OPERACIONES_INVENTARIO ||--o| VENTAS : salida
 OPERACIONES_INVENTARIO o|--o| DEVOLUCIONES : reposicion
 USUARIOS ||--o{ SESIONES : autentica
 DISPOSITIVOS ||--o{ SESIONES : identifica
 VINCULACIONES ||--o{ SESIONES_ESCANER : permite
 SESIONES_ESCANER ||--o{ EVENTOS_ESCANER : transmite
 DISPOSITIVOS ||--o{ OPERACIONES_SINCRONIZACION : origina
```

## Diccionario de 25 tablas
Notación: U unique, FK destino, ? nullable, `ts` timestamptz, `money` numeric(12,2), `v` bigint >0, `json` JSONB. Campos de seguimiento pueden agruparse, pero no omitir invariantes.

| N° | Tabla | Campos y restricciones |
|---|---|---|
| 01 | `categorias` | id UUID PK; nombre varchar(100) no vacío, U case-insensitive trim; descripcion text?; activo bool; version v; creado_en ts; actualizado_en ts. |
| 02 | `productos` | id PK; categoria_id FK; codigo_interno varchar(64) U inmutable; nombre varchar(200) no vacío; marca varchar(100)?; numero_parte varchar(100)?; descripcion text?; precio_venta money >0; stock_actual int >=0 default 0; stock_minimo int? >=0; activo bool; version v; version_stock v; creado_en, actualizado_en ts. |
| 03 | `codigos_barras` | id PK; producto_id FK; codigo varchar(128) U global incluso inactivo; tipo FABRICA/INTERNO; formato varchar(20); activo bool; version v; creado_en, actualizado_en ts. Como máximo un interno por producto histórico. |
| 04 | `operaciones_inventario` | id PK; dispositivo_id FK; usuario_id FK; tipo (STOCK_INICIAL, ENTRADA, VENTA, PERDIDA_DANO, DEVOLUCION_PROVEEDOR, DEVOLUCION_CLIENTE, AJUSTE, REVERSA); proveedor varchar(200)?; motivo text?; operacion_original_id FK propia? U para reversa única de operación no comercial; fecha ts; registrado_en ts. Motivo obligatorio para ajustes/salidas/reversa. |
| 05 | `movimientos_inventario` | id PK; operacion_id FK; producto_id FK; cantidad int !=0 con signo; stock_anterior int >=0; stock_resultante int >=0 = anterior + cantidad; creado_en ts; U(operacion_id, producto_id). |
| 06 | `conteos_inventario` | id PK; dispositivo_id FK; tipo GENERAL/PARCIAL; estado EN_CURSO/CONFIRMADO/CANCELADO; iniciado_en ts; finalizado_en ts?; operacion_ajuste_id FK? U; version v. Finalizado requerido para estado cerrado. |
| 07 | `detalles_conteo` | id PK; conteo_id FK; producto_id FK; stock_esperado int >=0; cantidad_contada int? >=0; version_stock v; observacion text?; U(conteo_id, producto_id). |
| 08 | `ventas` | id PK; codigo_venta varchar(64) U; usuario_id FK; dispositivo_id FK; operacion_inventario_id FK U; subtotal, descuento, total money >=0; total=subtotal-descuento; descuento<=subtotal; estado CONFIRMADA/ANULADA/DEVUELTA_PARCIAL/DEVUELTA_TOTAL; motivo_anulacion text?; nombre_negocio_snapshot varchar(200); fecha, registrado_en ts; version v. No persistir borradores comerciales múltiples. |
| 09 | `detalles_venta` | id PK; venta_id FK; producto_id FK; nombre_producto varchar(200); codigo_producto_snapshot varchar(64); cantidad int >0; precio_unitario money >0; subtotal money = cantidad*precio; descuento_asignado money >=0 <=subtotal; total money=subtotal-descuento_asignado; U(venta_id, producto_id). |
| 10 | `pagos` | id PK; venta_id FK; metodo EFECTIVO/YAPE/PLIN; importe money >0; efectivo_recibido money?; vuelto money?; fecha ts; U(venta_id, metodo). Para efectivo recibido>=importe, vuelto=recibido-importe, otros métodos NULL en ambos. |
| 11 | `devoluciones` | id PK; venta_id FK; dispositivo_id FK; usuario_id FK; operacion_inventario_id FK? U; tipo PARCIAL/TOTAL/ANULACION; motivo text no vacío; importe_total money >=0; fecha, registrado_en ts. |
| 12 | `detalles_devolucion` | id PK; devolucion_id FK; detalle_venta_id FK; cantidad int >0; reingresa_stock bool; importe money >=0; U(devolucion_id,detalle_venta_id,reingresa_stock) permite separar unidades aptas/no aptas. |
| 13 | `reembolsos` | id PK; devolucion_id FK; metodo EFECTIVO/YAPE/PLIN; importe money >0; fecha ts; U(devolucion_id,metodo). |
| 14 | `usuarios` | id PK; nombre_usuario varchar(80) U case-insensitive; password_hash text; activo bool; debe_cambiar_password bool; creado_en, actualizado_en ts. Una cuenta activa mediante índice parcial constante. |
| 15 | `sesiones` | id PK; usuario_id FK; dispositivo_id FK; token_hash text U (refresh); familia_id UUID; expiracion ts; ultimo_uso ts; rotado_en ts?; revocado_en ts?; creado_en ts. Historial de rotación para detectar reuse, nunca token plano. |
| 16 | `dispositivos` | id PK; usuario_id FK; nombre varchar(100); tipo MOBILE/DESKTOP; activo bool; prefijo_codigo varchar(24) U permanente; contador_producto bigint >=0; contador_venta bigint >=0 (marcas máximas aceptadas por servidor; asignación online serializada, validar códigos offline sin reutilización); ultima_conexion ts?; creado_en ts; revocado_en ts?; token_push protegido? (solo si se aprueba FCM). Índice único parcial por tipo activo. |
| 17 | `vinculaciones` | id PK; movil_id FK; desktop_id FK; fecha ts; revocado_en ts?; distinto dispositivo y tipos comprobados en servicio; una activa. |
| 18 | `tokens_vinculacion` | id PK; desktop_id FK; usuario_id FK; token_hash U; expiracion ts; utilizado_en ts?; creado_en ts. Un solo uso bajo bloqueo. |
| 19 | `control_operativo` | id smallint PK CHECK id=1; dispositivo_autorizado_id FK?; estado UNASSIGNED/MOBILE_ACTIVE/DESKTOP_ACTIVE/TRANSFERRING; version_control bigint >=0; generacion_servidor UUID (nueva tras restauración); ultimo_cursor bigint >=0; transferencia_id UUID?; origen_id FK?; destino_id FK?; etapa varchar?; cursor_requerido bigint?; secuencia_liberada bigint?; actualizado_en ts. Singleton, transición válida; ver protocolo. |
| 20 | `sesiones_escaner` | id PK; vinculacion_id FK; operacion_cliente_id UUID (contexto carrito/entrada/etc.); estado SOLICITADA/ACTIVA/PAUSADA/CERRADA; iniciado_en ts; vence_en ts; finalizado_en ts?; una no cerrada. |
| 21 | `eventos_escaner` | id PK (id_evento); sesion_id FK; codigo varchar(128); formato varchar(20); estado PENDIENTE/ACEPTADO/RECHAZADO; resultado json?; creado_en ts; confirmado_en ts?; hash_contenido text. |
| 22 | `operaciones_sincronizacion` | id PK (idempotency key); dispositivo_id FK; tipo_operacion varchar(60); secuencia_local bigint?; version_control bigint; contenido json; hash_contenido text; estado PROCESADA/CONFLICTO/RECHAZADA; resultado json?; error_codigo varchar(80)?; error_detalle json?; resolucion_id UUID?; creado_en_dispositivo ts; recibido_en ts; procesado_en ts?; resuelto_en ts?. U(dispositivo_id,version_control,secuencia_local) si no null. Incluye recibos de escrituras online de PC. |
| 23 | `cambios_sincronizacion` | id bigint PK (cursor asignado bajo lock, no secuencia libre); operacion_id FK a recibo?; grupo_id UUID; entidad varchar(50); entidad_id varchar(64) (UUID o ID singleton serializado como texto); tipo_cambio UPSERT/DESACTIVAR/ELIMINAR_TECNICO; version bigint; contenido json (snapshot permitido); fecha ts. No secretos. |
| 24 | `auditoria` | id PK; usuario_id FK? (sistema/admin técnico puede ser actor especial); dispositivo_id FK?; actor_tipo OWNER/ADMIN/SISTEMA; accion varchar(80); entidad varchar(50); entidad_id varchar(64)? (UUID o ID singleton como texto); valor_anterior json?; valor_nuevo json?; motivo text?; fecha_operacion, fecha_servidor ts; operacion_id UUID?. Append-only. |
| 25 | `configuracion_negocio` | id smallint PK CHECK id=1; nombre_negocio varchar(200) no vacío; moneda varchar(3) CHECK PEN; zona_horaria varchar(50) CHECK America/Lima; version v; actualizado_en ts. |

## Restricciones cruzadas y atomicidad
- Stock sólo por servicio de inventario; UPDATE de stock y movimiento en misma transacción; `version_stock` aumenta si cambia stock, `version` para cambios comerciales, ambos se sincronizan. Kardex orden por commit/operación, no reloj móvil. Cantidad cero no crea movimiento. No permitir revertir VENTA/DEVOLUCION_CLIENTE desde reversa genérica. Una reversa no comercial restaura exactamente deltas inversos si stock suficiente; no se permite revertir una reversa en MVP sin decisión adicional.
- El servidor inicia transacción, bloquea fila control `FOR UPDATE`, verifica recibo idempotente, valida autoridad, bloquea productos ordenados por UUID, valida estados y versiones, ejecuta servicio, guarda auditoría/recibo/cambios, commit; evento WS solo tras commit. READ COMMITTED; no commit por repositorio. Conservar conflicto en transacción separada de cambios comerciales revertidos, coordinada para que no se registre éxito falso. Reintentar deadlock/transient con mismo ID, no reintentar errores permanentes a ciegas.
- `CHECK` intra-fila no sustituye reglas entre tablas: suma detalles=venta, suma descuento asignado=descuento, pagos=total, movimiento de venta=-cantidad, devoluciones referencian detalle de misma venta, no exceden cantidad/importe acumulado, reembolsos=importe devuelto. Validar bajo locks; tests reales. Si se añade trigger diferido, documentar. Privilegios limitados y ningún UPDATE/DELETE de movimientos/auditoría/line items confirmados. Venta puede actualizar estado/versión por devolución, no cambiar importes históricos. Recibos pueden registrar estado de resolución; contenido/hash originales inmutables. Nunca borrado físico en MVP para entidades comerciales.
- Conteo parcial: elegir SKUs, guardar base/version_stock, nullable no contado, confirmar solo contados; general advierte pendientes, requiere confirmar explícitamente exclusión; si versión cambia, revisar antes de aplicar. Un ajuste derivado por conteo confirmado, sin mutación si diferencia cero. No ventas durante conteo activo como opción UI conservadora o comprobar versión al final. Sincronizar conteo y ajuste de forma atómica en su confirmación.
- Dinero: descuento fijo prorrateado entre líneas según subtotales. Trabajar en céntimos; cuota exacta racional, piso por línea, distribuir céntimos sobrantes por mayor resto y desempate UUID. Para devolución de q unidades, usar importe acumulado determinista `floor(total_linea * acumuladas / cantidad_vendida)` menos importe previamente devuelto de esa línea; al devolver todas se obtiene exactamente total_linea. Reembolso total= suma líneas y ningún reembolso acumulado supera total. Si devolución parcial previa, no permitir anulación que doble reembolse; completar devolución restante. Separar aptas y dañadas. Cualquier excepción de cortesía necesita ADR. Venta total cero: no filas pago; devolución cero: no filas reembolso.
- Código de fábrica: conservar ceros y mayúsculas/minúsculas exactas; quitar solo delimitadores de transporte explícitos, no normalizar arbitrariamente. Validar simbología y checksum cuando corresponda. Normalizar equivalencia UPC-A/EAN-13 con cero inicial con política determinista y conservar representación escaneable; documentar tests. No generar internos cuando existe código de fábrica. Interno permanece válido si se añade código de fábrica después; nunca reutilizar al desactivar. Prefijo instalación reservado online y contador almacenado de manera transaccional; no restaurar contador antiguo desde copia; nuevos dispositivos nuevos prefijos. Bloquear colisiones con código de fábrica (conflicto manual). UUID principal independiente del código imprimible.
- Importes en API máximo 999999999999 céntimos, rechazar overflow de suma/multiplicación. Usar Decimal exacto, cantidades int estrictas, no booleanos/float. Fechas de negocio en UTC, reportes agrupan día local America/Lima, incluir fecha servidor separada. No corregir reloj silenciosamente; advertir desviaciones significativas.

## Índices iniciales (además PK/UNIQUE automáticos)
`productos(categoria_id)`, `productos(lower(nombre))`, `productos(lower(marca))`, parcial `(stock_actual) WHERE activo AND stock_minimo IS NOT NULL AND stock_actual <= stock_minimo`; `codigos_barras(producto_id)`; `movimientos_inventario(producto_id,creado_en,id)`, `(operacion_id)` si no cubierto; `operaciones_inventario(fecha,id)`; `ventas(fecha DESC,id)`, `(estado,fecha,id)`; `detalles_venta(producto_id,venta_id)`; `pagos(venta_id,metodo)` U; `devoluciones(venta_id,fecha)`; `detalles_devolucion(detalle_venta_id)`; `reembolsos(devolucion_id,metodo)` U; `sesiones(dispositivo_id,revocado_en)`, `tokens_vinculacion(expiracion)`; `eventos_escaner(sesion_id,creado_en)`; `operaciones_sincronizacion(dispositivo_id,estado,recibido_en)`; `auditoria(fecha_servidor DESC,id)`; índice PK cambios para cursor. Indexar restantes FK usados, evitar redundantes. Unicidad parcial constantes para singleton activo (`usuarios`, `vinculaciones`, `sesiones_escaner`); por tipo activo en dispositivos. Para búsqueda contains/acentos: inicialmente ILIKE y búsqueda normalizada comprobada; medir con 10k SKUs antes de `pg_trgm`/GIN. Verificar EXPLAIN ANALYZE en dev.

## Migraciones Alembic
Orden: esquema/roles-config → usuarios/dispositivos/sesiones → catálogo → inventario → ventas/pagos → devoluciones → vinculación/control → escáner → sync → auditoría/índices. IDs reales de Alembic, no nombres rígidos. Crear seeds solo configuración/control, sin categorías o contraseñas por defecto. Propietario mediante CLI con entrada segura. Probar upgrade, downgrade reversible, upgrade y permisos en PostgreSQL real. No ejecutar contra producción.

## SQLite/Room (móvil)
Tablas locales para categorías, productos, códigos, ventas, detalles, pagos, entradas/movimientos pendientes, conteos/detalles, devoluciones recientes, configuración, auditoría local, control/cache de versión, meta cursor/contadores y `cola_operaciones`. Base sincronizada y proyección con pendientes; puede implementarse con tablas base + proyección o capas equivalentes transaccionales (ver sync). UUID TEXT, dinero INTEGER céntimos, cantidades INTEGER, versiones INTEGER, fechas UTC TEXT o epoch documentado. FKs y migraciones Room, no fallback destructivo. Cola: id UUID PK, secuencia_local única por época, tipo, version_control, contenido JSON inmutable, hash, estado, intentos, último_error, fecha local, sincronizado_en?, dependencias/recibo. Conservar pendientes sin límite de 30 días; purgar histórico sincronizado solo si no hay dependencia. Secretos fuera de Room. Desktop sin base comercial offline; diario mínimo de confirmación incierta persistido con ID/cuerpo hash, protegido y limpiado tras reconciliación.
