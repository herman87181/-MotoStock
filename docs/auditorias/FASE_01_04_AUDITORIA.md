# Auditoría técnica independiente — MotoStock, fases 1 a 4 (backend)

| Campo | Valor |
|---|---|
| Fases auditadas | 1 (auth/dispositivos), 2 (catálogo/inventario), 3 (ventas/devoluciones/reportes), 4 (control, sync, transferencia) |
| Commit auditado | `0060cfd` sobre `10806ca` (implementación de OpenCode) y `c83f594` (fase 0) |
| Fecha | 2026-12-07 |
| Auditor | Claude Code, con método `docs/10_implementacion_pruebas.md` § "Revisión y auditoría por Claude Code" |
| Entorno | PostgreSQL 17 local de pruebas (`127.0.0.1:5433/motostock_test`, desechable); Python 3.13 vía uv |
| Dictamen | **REQUIERE_CORRECCIONES**. Al auditar: 3 P0, 13 P1, 11 P2, 4 P3. Tras los bloques 1–6 (§11): 0 P0, 6 P1, 9 P2 y 4 P3 abiertos. Tras los bloques 7–10 (§12): 0 abiertos; **LISTA_PARA_REVISIÓN del propietario** |

No se modificó código de implementación durante esta auditoría. Archivos creados:
este informe y la evidencia en `docs/auditorias/evidencia/`.

---

## 1. Resumen ejecutivo

El backend está bien estructurado y cubre todas las rutas del contrato. Lo que se
pudo verificar funciona: las 70 operaciones del OpenAPI coinciden 1:1 con
`docs/05_api_rest.md`; el fencing resiste concurrencia real (11 pruebas con hilos y
transacciones separadas); el pull no corta grupos; el bootstrap usa REPEATABLE
READ; el JWT fija HS256, `iss` y `aud`; `auditoria` y `pagos` son append-only para
el rol runtime. La suite del repositorio pasa 54/54.

Los problemas están en las reglas de borde de dinero, devoluciones y
sincronización. Los reproduje con 19 sondeos contra PostgreSQL real:

- **P0 — dinero:** devoluciones parciales sucesivas reembolsan más de lo cobrado (2001 de 2000 céntimos).
- **P0 — stock/venta:** una anulación parcial deja la venta `ANULADA` con unidades sin devolver ni reponer.
- **P0 — pérdida de una venta:** resolver un conflicto de venta enlazándolo a un recibo de otra operación (p. ej. una entrada) hace desaparecer la venta física.
- **P1 — sync:** un push mal formado da 500 y bloquea la cola del móvil; tras un conflicto el servidor sigue procesando secuencias posteriores; el pull no lleva el stock resultante; el bootstrap trunca a 200 ventas.
- **P1 — autoridad:** el primer login móvil obtiene autoridad sin bootstrap; `release` confía en `sin_pendientes` del cliente; no hay forma de recuperar una transferencia atascada; `generacion_servidor` no se valida nunca.

**Recomendación:** no avanzar a la fase 5 (Android offline) hasta cerrar los P0 y,
como mínimo, los P1 de sincronización (H-04 a H-08, H-12, H-13). La fase 5 se apoya
directamente en el push, pull y bootstrap.

---

## 2. Método y alcance

1. Lectura completa de los módulos `auth`, `devices`, `control`, `categories`,
   `products`, `inventory`, `sales`, `reports`, `sync`, `core/operaciones.py`, la
   migración inicial y los tests existentes, contrastados con `docs/02`, `04`, `05`
   y `07`.
2. Formulé hipótesis de defecto y escribí un sondeo de integración por hipótesis.
   Cada sondeo usa la app real (`TestClient` sin overrides) contra PostgreSQL y
   **afirma el comportamiento observado**. Si pasa, el defecto queda reproducido;
   si falla, la hipótesis queda refutada (caso S15).
3. Las líneas citadas se verificaron sobre `0060cfd`.

**Reproducción de toda la evidencia:**

```bash
make db-test-up   # o el contenedor de pruebas ya levantado en :5433
cd backend
cp ../docs/auditorias/evidencia/sondeos_fase_01_04.py tests/integration/test_sondeos_auditoria.py
PYTHONPATH=. uv run pytest -p tests.conftest -p tests.integration.conftest \
  tests/integration/test_sondeos_auditoria.py --rootdir=. -s
rm tests/integration/test_sondeos_auditoria.py
```

Resultado registrado: `19 passed` (salida completa con UUID enmascarados en
`evidencia/sondeos_fase_01_04_resultado.txt`). Cada sondeo imprime una línea
`[EVIDENCIA]` con los valores observados.

**Fuera de alcance:** WebSocket/escáner (fase 7), PDF/etiquetas (fase 8), clientes
Android/escritorio, backup/restore, despliegue, rendimiento con 10k SKUs.

---

## 3. Hallazgos P0

### H-01 · P0 · Devoluciones parciales reembolsan más de lo cobrado

- **Archivo/línea:** `backend/app/modules/sales/service.py:581`. El importe de cada devolución se calcula aislado: `round(q × total_linea / cantidad)`.
- **Reproducción:** sondeo **S01**. Venta de 3 uds. con total de línea 2000 céntimos y tres devoluciones de 1 ud.
  `[EVIDENCIA] importes=[667, 667, 667]; total_reembolsado=2001`.
- **Impacto:** se reembolsa 1 céntimo por encima de lo cobrado. Con más unidades o descuentos prorrateados el exceso crece hasta `cantidad/2` céntimos por línea. Además, el resumen diario resta más de lo vendido.
- **Regla:** `docs/04` § Dinero exige `floor(total_linea × acumuladas / cantidad_vendida) − ya_devuelto` y que "ningún reembolso acumulado supera total". También AC-15, RN-47 y RF-34/35.
- **Corrección propuesta:** en la misma transacción, bloquear el detalle y sumar las cantidades e importes ya devueltos de esa línea. Calcular el importe con la fórmula acumulativa. Rechazar si el reembolso declarado no coincide.
- **Prueba de regresión:** parametrizar cantidades de 1 a 7 y totales con restos (2000, 1001, 999999999999). Probar todas las particiones de devoluciones y comprobar que la suma final es exactamente `total_linea` y que ningún prefijo la supera. Cubrir también devoluciones concurrentes sobre la misma línea.

### H-02 · P0 · Anulación parcial deja la venta ANULADA con unidades pendientes

- **Archivo/línea:** `sales/service.py:729` y `:743`. La anulación acepta los `detalles` que envía el cliente aunque no cubran todas las unidades, y luego fija `venta.estado = "ANULADA"`.
- **Reproducción:** sondeo **S02**. Venta de 3 uds. y anulación declarando 1.
  `[EVIDENCIA] anulacion=200; estado=ANULADA; devolver_resto=409; codigo=VENTA_ANULADA`.
- **Impacto:** quedan 2 unidades vendidas con estado ANULADA. Su importe no se reembolsó y su stock no se repuso, y no se pueden devolver después. El stock y el reporte diario quedan incoherentes con la realidad.
- **Regla:** `docs/05` § DevolucionAlta: "Para anulación aplicar a todas las cantidades pendientes". También RN-34 y AC-16.
- **Corrección propuesta:** para `tipo=ANULACION`, el servidor deriva las cantidades pendientes de cada línea. El cliente solo indica qué parte es apta para reingreso; ver H-21. Rechazar con 422 si los `detalles` no cubren exactamente lo pendiente. Si hubo una devolución previa, aplicar la ruta "completar como devolución" que ya existe (`tipo TOTAL`).
- **Prueba de regresión:**
  - Anulación con detalles incompletos → 422 y venta CONFIRMADA sin cambios.
  - Anulación completa → stock repuesto solo de lo apto y reembolso igual al total.
  - Devolución parcial seguida de anulación → se completa como devolución sin doble reembolso.

### H-03 · P0 · Resolver un conflicto de venta con un recibo ajeno hace desaparecer la venta

- **Archivo/línea:** `backend/app/modules/sync/service.py:713`. `VINCULAR_RECIBO` solo exige que el recibo destino sea del mismo dispositivo y esté `PROCESADA`. No comprueba que sea del mismo tipo ni que materialice la misma venta.
- **Reproducción:** sondeo **S18**. Una venta de 50 uds. queda en conflicto por stock y se resuelve enlazándola al recibo de una ENTRADA.
  `[EVIDENCIA] status=200; ventas_registradas=0`.
- **Impacto:** el conflicto queda "resuelto" y la cola avanza, pero la venta física nunca se registra. Es pérdida de una venta cobrada y descuadre de stock y caja.
- **Regla:** `docs/07` § Resolución manual: "Nunca descartar una venta físicamente realizada… Si venta existe, vincular recibo ya confirmado". También RN-71 y AC-20.
- **Corrección propuesta:** exigir que el recibo destino tenga el mismo `tipo` y que su resultado sea una venta con el mismo contenido comercial: líneas, cantidades, total y pagos. La comparación se hace contra el payload canónico del conflicto. Registrar el motivo en auditoría. Esto debe cerrarse junto con H-13, el schema de resolución por tipo.
- **Prueba de regresión:**
  - Enlazar con un recibo de otro tipo → 409/422.
  - Enlazar con una venta de contenido distinto → rechazo.
  - Enlazar con una venta equivalente → OK y la venta sigue contándose una vez.

---

## 4. Hallazgos P1

### H-04 · P1 · Push con contenido mal formado devuelve 500 y bloquea la cola

- **Archivo/línea:** `sync/service.py:396`. El `except Exception:` deja escapar como error interno el `ValidationError` de Pydantic que se produce al validar el payload por tipo. No se guarda ningún recibo.
- **Reproducción:** **S03**. `[EVIDENCIA] push mal formado: status=500 … ERROR_INTERNO`.
- **Impacto:** el móvil interpreta el 500 como fallo transitorio y reintenta indefinidamente la misma secuencia. La cola queda bloqueada sin conflicto visible.
- **Regla:** `docs/07` paso 2–3: "Una operación inválida confirmada localmente queda conflicto"; "No usar éxito falso por excepción capturada". También AC-20.
- **Corrección propuesta:** capturar `ValidationError` y los errores de negocio, y guardar el conflicto con su causa (`PAYLOAD_INVALIDO`). Solo los errores transitorios de base de datos producen rollback y 5xx.
- **Prueba de regresión:** un push con un payload que viola el schema queda en `CONFLICTO` con un código estable. El reenvío devuelve el mismo recibo.

### H-05 · P1 · Tras un conflicto, el servidor procesa la secuencia siguiente

- **Archivo/línea:** `sync/service.py:347`. La secuencia esperada es `max(secuencia) + 1` sin mirar si hay conflictos abiertos del dispositivo en esa época.
- **Reproducción:** **S04**. `[EVIDENCIA] primero=CONFLICTO; segundo=PROCESADA` (en lotes separados).
- **Impacto:** operaciones que dependen de la que quedó en conflicto se aplican igual, como una venta de un producto cuya creación falló o un stock proyectado distinto. Se rompe el orden causal que el móvil asume.
- **Regla:** `docs/07` paso 2: "bloquea avance hasta resolución". También D03, RN-68 y AC-20 ("dependencia no ejecuta tras error").
- **Corrección propuesta:** si existe un conflicto abierto del dispositivo, rechazar las secuencias posteriores con `CONFLICTO_PENDIENTE`, sin consumir secuencia y sin guardar recibo.
- **Prueba de regresión:** un conflicto seguido de N+1 en otro lote → rechazado. Tras resolver, N+1 se procesa.

### H-06 · P1 · `release` confía en `sin_pendientes` del cliente

- **Archivo/línea:** `control/service.py:346` y `:366`.
  - Sin `secuencia_final` basta con que `sin_pendientes` sea verdadero.
  - Con `secuencia_final`, el máximo de recibos se calcula sin filtrar por la época de la transferencia.
- **Reproducción:** **S05**. Release sin `secuencia_final` → `200`, etapa `ORIGEN_LIBERADO`, `secuencia_liberada: None`.
- **Impacto:** un móvil con pendientes no enviados, por un bug de cliente o por reinicio, puede liberar el control. La PC recibe autoridad y esas operaciones llegarán después, fuera de época, como conflictos. El riesgo es de doble escritor lógico.
- **Regla:** `docs/05`: "No confiar únicamente en `sin_pendientes` del móvil; verificar secuencia final de recibos y ausencia de conflictos". También AC-23.
- **Corrección propuesta:**
  - Exigir `secuencia_final` cuando el origen es el móvil.
  - Verificar que todas las secuencias `1..secuencia_final` de esa época tengan recibo definitivo y que no haya conflictos abiertos.
  - Filtrar por `version_control` de la época.
- **Prueba de regresión:** release sin `secuencia_final` → 422. Release con hueco o conflicto → 409. Release con recibos de otra época → no cuentan.

### H-07 · P1 · Primer login móvil obtiene autoridad sin bootstrap

- **Archivo/línea:** `auth/service.py:177` y `core/operaciones.py:126`. Con el control en `UNASSIGNED`, el login o la primera mutación de cualquier dispositivo asignan autoridad.
- **Reproducción:** **S06**. `[EVIDENCIA] primer login móvil: control=MOBILE_ACTIVE`.
- **Impacto:** un móvil sin base local sincronizada puede vender offline desde cero, sin catálogo ni stock base. El invariante de "autoridad tras bootstrap" se rompe.
- **Regla:** `docs/03` D05: "El primer móvil recibe autoridad tras bootstrap". También RN-70.
- **Corrección propuesta:** no asignar autoridad en el login. Asignarla en un paso explícito tras completar el bootstrap: `activate` con cursor de bootstrap, o equivalente documentado en una ADR. Para la PC, decidir en la ADR si puede recibirla automáticamente.
- **Prueba de regresión:**
  - Login móvil → control sigue `UNASSIGNED`.
  - Mutación sin bootstrap → `SIN_AUTORIDAD`.
  - Bootstrap seguido de activación → `MOBILE_ACTIVE`.

### H-08 · P1 · El pull no transmite el stock resultante

- **Archivo/línea:** `sales/service.py:391`. En `cambios_sincronizacion` una venta emite solo `entidad="venta"`. No emite el snapshot del `producto` (stock y `version_stock`) ni la `operacion_inventario`. Lo mismo pasa con las devoluciones.
- **Reproducción:** **S07**. Venta de 2 uds. con stock 5→3.
  `[EVIDENCIA] entidades=['venta']; menciona_stock_actual=False`.
- **Impacto:** el móvil no puede actualizar su base sincronizada B con ventas hechas en la PC. Su stock proyectado queda desfasado hasta un nuevo bootstrap, y podría vender stock inexistente offline.
- **Regla:** `docs/07` § Bootstrap/pull: "Cada grupo incluye cambios de producto/stock/venta/movimientos/auditoría pertinentes". También RN-72 y AC-22.
- **Corrección propuesta:** en cada transacción comercial, emitir en el mismo grupo los snapshots de los productos afectados y la operación de inventario. Revisar también entradas, ajustes, conteos y devoluciones.
- **Prueba de regresión:** para cada tipo de operación, comprobar que el pull posterior contiene el producto con el `stock_actual` y la `version_stock` nuevos, en el mismo grupo.

### H-09 · P1 · Exportación Excel permite inyección de fórmulas

- **Archivo/línea:** `backend/app/modules/reports/service.py:127`. Además, la línea 134 escribe `float(producto.precio_venta)`.
- **Reproducción:** **S08**. Un producto con nombre `=HYPERLINK("http://x","clic")` genera una celda de tipo `f`, es decir, fórmula.
- **Impacto:** al abrir el Excel se ejecuta la fórmula: enlaces, exfiltración y DDE en versiones antiguas. El `float` viola la regla de dinero.
- **Regla:** `docs/09` § Excel: "sanitizar valores de texto para evitar fórmulas inyectadas". También AC-30 y AGENTS.md (no `float` para dinero).
- **Corrección propuesta:** prefijar con `'` o forzar `data_type="s"` en textos que empiecen por `= + - @ \t \r`. Escribir el precio como `Decimal` con formato numérico de 2 decimales.
- **Prueba de regresión:** nombres con cada prefijo peligroso producen una celda de tipo `s`. El precio se lee exacto y no es `float`.

### H-10 · P1 · Bootstrap trunca a 200 ventas y sin detalles

- **Archivo/línea:** `sync/service.py:513`, con `limite=200` fijo.
- **Reproducción:** **S11**. `[EVIDENCIA] ventas_en_bd=205; ventas_en_bootstrap=200; trae_detalles=False`.
- **Impacto:** un móvil nuevo pierde ventas de su ventana de 30 días. Sin detalles no puede mostrar comprobantes ni iniciar devoluciones.
- **Regla:** RN-62 ("últimos 30 días de ventas"), RN-88 y AC-22.
- **Corrección propuesta:** el bootstrap entrega todas las ventas de 30 días con detalles y pagos. Si el tamaño lo exige, paginar el bootstrap dentro del mismo snapshot con un cursor fijado. Documentarlo en la ADR de sync.
- **Prueba de regresión:** 205 ventas en la ventana → 205 en bootstrap con detalles. Una venta de hace 31 días no aparece.

### H-11 · P1 · Push de un móvil sin autoridad consume secuencia y bloquea su logout

- **Archivo/línea:** `sync/service.py:386`. El error `SIN_AUTORIDAD` se guarda como conflicto definitivo del dispositivo.
- **Reproducción:** **S19**. `[EVIDENCIA] estado=CONFLICTO; codigo=SIN_AUTORIDAD; logout=409; logout_codigo=PENDIENTES_SINCRONIZACION`.
- **Impacto:** un móvil que envía antes de recibir autoridad, o tras perderla, queda con un conflicto que no se puede resolver (H-13). Por RN-75 nunca podrá cerrar sesión. El problema es distinto si las operaciones se crearon offline con un permiso válido; esto requiere decisión (ver ADR).
- **Regla:** `docs/07` paso 2. La validación de autoridad, época y etapa precede al procesamiento. Una época obsoleta se conserva "para conciliación manual, no aceptarlas automáticamente".
- **Corrección propuesta:** distinguir dos casos.
  - Rechazo de fencing de una operación generada fuera de época: respuesta 409 sin consumir secuencia.
  - Conflicto comercial: se guarda y bloquea.
  - Definir en una ADR cómo se concilian las operaciones de una época antigua.
- **Prueba de regresión:** un push sin autoridad no crea recibo ni consume secuencia, y el logout queda bloqueado solo por pendientes reales del cliente.

### H-12 · P1 · `generacion_servidor` no se valida en mutaciones ni en push

- **Archivo/línea:** solo se lee y se devuelve en `auth/service.py:46`, `control/service.py:53` y `sync/service.py:525,575`. No hay cabecera ni campo en las mutaciones, ni comparación alguna.
- **Reproducción:** inspección (`grep -rn generacion_servidor backend/app`). No requiere sondeo: la validación no existe.
- **Impacto:** tras restaurar un backup, un cliente con una época numérica antigua coincidente puede escribir. Es justo el escenario que esta protección debía cubrir.
- **Regla:** `docs/07` § Restauración: "El backend debe definir esta cabecera/campo en OpenAPI **antes de implementar fase 4**". También D13.
- **Corrección propuesta:** una ADR que fije la cabecera (p. ej. `X-Generacion-Servidor`) y el campo en el sobre de sync. Validarla junto a `X-Control-Version` en `validar_autoridad` y regenerar el OpenAPI.
- **Prueba de regresión:** una generación distinta con la misma época → 409 `GENERACION_OBSOLETA` sin efecto.

### H-13 · P1 · Resolución de conflictos solo admite `VINCULAR_RECIBO`

- **Archivo/línea:** `sync/service.py:695`.
- **Reproducción:** inspección. Cualquier otra acción devuelve 422. Un conflicto por stock insuficiente, el caso más probable en la práctica, no tiene resolución posible.
- **Impacto:** cola del móvil bloqueada indefinidamente (H-05) y logout bloqueado (H-11).
- **Regla:** `docs/10` línea 20: "antes de fase 4 cerrar schemas de resolución por tipo". También `docs/07` § Resolución manual (registrar una operación corregida bajo autoridad) y RN-71.
- **Corrección propuesta:** una ADR con acciones por tipo: `VINCULAR_RECIBO`, `REGISTRAR_CORREGIDA` (con ajuste de conteo previo justificado) y `DESCARTAR_NO_COMERCIAL`, esta última solo para operaciones no comerciales y nunca para ventas. Implementarlas con auditoría.
- **Prueba de regresión:** un conflicto de venta por stock se resuelve con conteo y operación corregida → la venta existe, el stock es correcto y la cola avanza. Descartar una venta → rechazado.

### H-14 · P1 · No existe recuperación de transferencia atascada

- **Archivo/línea:** no hay endpoint de cancelación. `cli.py` solo tiene `crear-propietario` y `restablecer-password`.
- **Reproducción:** inspección. En una transferencia PC→móvil donde el móvil nunca activa, el control queda en `TRANSFERRING` / `ORIGEN_LIBERADO` y la PC no puede vender. El código no tiene ninguna salida para este estado.
- **Impacto:** el negocio queda sin poder vender desde ningún dispositivo hasta intervenir la base a mano.
- **Regla:** `docs/10` línea 20: "protocolo de recuperación de transferencia cancelada" antes de fase 4. También `docs/07` tabla de fallos (admin técnico) y AC-24.
- **Corrección propuesta:** una ADR más un comando CLI de administrador técnico, auditado, que cancele o reasigne la transferencia con una nueva época. Solo debe permitirse cuando el origen no pueda tener escrituras pendientes, por ejemplo con `ORIGEN_LIBERADO` desde la PC.
- **Prueba de regresión:** la transferencia atascada se cancela por CLI → nueva época, la PC recupera autoridad y un `activate` tardío del móvil se rechaza.

### H-15 · P1 · Faltan las ADR exigidas antes de la fase 4

- **Archivo/línea:** `docs/decisiones/` solo contiene `ADR-0001-versiones-fase-0.md`.
- **Impacto:** H-11 a H-14 son consecuencia directa de decisiones que no se tomaron por escrito.
- **Regla:** `docs/10` línea 20 y AGENTS.md ("documenta compatibilidad y ADR antes de cambiar contratos").
- **Corrección propuesta:**
  - ADR-0002: resolución de conflictos por tipo.
  - ADR-0003: recuperación de transferencias y conciliación de épocas obsoletas.
  - ADR-0004: `generacion_servidor` y su contrato.
  - ADR-0005: retención de recibos y resultados.
  - ADR-0006: asignación inicial de autoridad (H-07).
- **Prueba de regresión:** no aplica; es documental.

### H-16 · P1 (hipótesis de riesgo) · Sin límite de intentos de login

- **Reproducción:** **S14**. 25 logins fallidos seguidos → todos `401`, ningún `429`.
- **Impacto:** permite fuerza bruta online contra la única cuenta. Argon2id frena cada intento, pero no limita su cantidad.
- **Regla:** la especificación no fija un límite explícito. AC-01 pide probar "límites" del login, lo que es ambiguo. Lo clasifico P1 por ser una cuenta única con todos los permisos. **Requiere decisión del usuario** si se considera fuera del MVP.
- **Corrección propuesta:** un contador en PostgreSQL por usuario normalizado y por IP, con bloqueo progresivo (p. ej. 5 fallos → 1 min, duplicando hasta 15 min). Respuesta 429 con `Retry-After` y auditoría del bloqueo. Sin Redis.
- **Prueba de regresión:** N fallos → 429. El éxito tras la espera reinicia el contador. La respuesta no revela si el usuario existe.

---

## 5. Hallazgos P2

| ID | Hallazgo | Archivo/línea | Evidencia | Regla | Corrección propuesta | Prueba de regresión |
|---|---|---|---|---|---|---|
| H-17 | El rol runtime `motostock_app` puede hacer `DELETE` en `ventas` y `operaciones_sincronizacion`. Solo 7 tablas tienen revocación. | migración `20261207_1f4843e4236c_esquema_inicial.py:521-525` | **S09**: DELETE permitido en ambas; `auditoria` y `pagos` → `InsufficientPrivilege` | AGENTS.md "no modificar registros comerciales confirmados destructivamente"; AC-31 | Nueva migración con `REVOKE DELETE` (y `UPDATE` donde proceda) en tablas comerciales y de recibos; revisar la lista completa | Prueba de privilegios por tabla con el rol runtime |
| H-18 | Un importe por encima de `NUMERIC(12,2)` da 500 | validación de venta (subtotal sin tope) | **S10**: subtotal 1 999 999 999 998 → `500` | `docs/04`: "rechazar overflow de suma/multiplicación" | Validar en el servicio que subtotal, descuento y total ≤ 999999999999 → 422 | Línea con precio×cantidad en el límite y en límite+1 |
| H-19 | La PC puede registrar ventas y devoluciones online con `fecha` arbitraria (−365 días) | `sales/service.py:305` | **S12**: `201`, fecha 2025-12-08 | RN-85 (fechas local/servidor). Sin cota explícita: **hipótesis de riesgo** para reportes diarios | Para la PC online, ignorar o acotar `fecha` (± minutos) y guardar siempre `registrado_en` del servidor. Mantener la fecha de dispositivo solo en sync | Fecha fuera de tolerancia → 422, o se usa la del servidor |
| H-20 | El logout de la PC siempre falla con `CONTROL_ACTIVO` mientras tiene el control | `auth/service.py:266` | **S13**: `409 CONTROL_ACTIVO` | RN-75 bloquea logout por *pendientes*; la PC no tiene pendientes offline | Permitir el logout de la PC liberando o conservando el control según una ADR, o documentar el flujo "liberar → logout" en la UI | Logout de la PC con control → comportamiento documentado |
| H-21 | Una devolución no puede separar unidades aptas y dañadas de la misma línea | `sales/service.py:558` (rechaza `detalle_venta_id` repetido) | Inspección | `docs/04`: "Separar aptas y dañadas"; `docs/05`: "cantidades recuperadas aptas/no aptas"; AC-15 | Cambiar el detalle a `{cantidad_apta, cantidad_danada}`, o permitir dos entradas por línea con distinto `reingresa_stock`. Requiere un cambio de contrato con ADR | 3 uds.: 2 aptas y 1 dañada → stock +2 y reembolso de 3 |
| H-22 | No se puede confirmar un conteo si hubo cualquier venta del producto, y no hay forma de re-basar | `inventory/service.py:769` | **S17**: `409 VERSION_STOCK_OBSOLETA` | AC-08 pide impedir ajustes *obsoletos*, pero el flujo debe poder continuar | Endpoint o acción para re-basar las líneas afectadas (nueva base y version_stock) conservando lo contado, con confirmación | Venta durante el conteo → re-base → confirmar OK con delta correcto |
| H-23 | `debe_cambiar_password` no se aplica en el servidor | `cli.py:71`; sin comprobación en auth | Inspección | `docs/08` § cuenta (contraseña temporal del CLI) | Con la bandera activa, el login emite una sesión restringida que solo permite cambiar la contraseña | Login con bandera → mutación 403; cambio de contraseña → OK |
| H-24 | Mientras el móvil está en `DRENANDO_MOVIL` se le permiten escrituras REST, no solo push | `core/operaciones.py:131-136` | Inspección | `docs/07` paso 2: el móvil está "congelado" y solo drena | En `DRENANDO_MOVIL` aceptar únicamente push de secuencias ≤ la final | Mutación REST del móvil en drenado → 409 |
| H-25 | El ajuste derivado de un conteo usa `uuid4()` del servidor, no un ID determinista | `inventory/service.py:797` | Inspección | RN-66/67 (IDs generables por el cliente; idempotencia) | Derivar un UUIDv5 del ID del conteo, o recibirlo del cliente | Reintento de confirmación → mismo `operacion_ajuste_id` |
| H-26 | 11 de 70 operaciones OpenAPI no documentan respuestas 4xx | OpenAPI exportado | Inspección del JSON exportado | AC-35, RNF-20 | Declarar `responses` con el modelo de error uniforme en los routers | Prueba que recorre el OpenAPI y exige el esquema de error en todas las mutaciones |
| H-27 | No se valida el checksum de EAN/UPC y `formato` es texto libre | `products/service.py:301` | **S16**: EAN-13 con checksum inválido → `201` | `docs/04`: "Validar simbología y checksum cuando corresponda"; AC-04 | `formato` como enum; validar el dígito de control de EAN-8/13 y UPC-A. Code128 libre | EAN con checksum malo → 422; válido con ceros a la izquierda → se conserva exacto |

---

## 6. Hallazgos P3

| ID | Hallazgo | Archivo/línea | Corrección |
|---|---|---|---|
| H-28 | El desempate del prorrateo de descuento usa el índice de la línea, no el UUID | `sales/service.py:72` | Ordenar por `(resto desc, detalle_id)` como pide `docs/04`, para que el resultado sea idéntico en Kotlin y Dart |
| H-29 | El reporte diario cuenta ventas anuladas en `ventas_confirmadas` | `reports/service.py:34` | Contar solo `estado != ANULADA`, o renombrar el campo |
| H-30 | `CodigoEntrada` no aplica el validador de `strip` de delimitadores de transporte | `products/schemas.py` | Reutilizar el validador común (sin normalizar mayúsculas ni ceros) |
| H-31 | Los productos se bloquean en el orden del cliente, no ordenados por UUID | servicios de venta e inventario | Ordenar por UUID antes de `FOR UPDATE`. Hoy el lock global de control lo mitiga, pero `docs/07` paso 3 lo exige |

---

## 7. Verificado correcto

| Aspecto | Evidencia |
|---|---|
| Rutas del contrato | Las 70 operaciones del OpenAPI coinciden 1:1 con `docs/05` |
| Fencing bajo concurrencia | 11 pruebas en `tests/integration/test_concurrencia.py` (hilos y sesiones separadas): sin stock negativo, sin doble venta, versión de control serializada |
| Idempotencia | El recibo se comprueba antes del fencing; mismo ID con distinto contenido → rechazo (pruebas existentes y de concurrencia) |
| Pull | Entrega grupos completos y en orden de cursor |
| Bootstrap | REPEATABLE READ con cursor coherente (salvo truncado, H-10) |
| JWT | HS256 explícito, `iss`/`aud`, sesión verificada en cada petición |
| Append-only | `auditoria` y `pagos` rechazan UPDATE/DELETE del rol runtime (S09) |
| Código duplicado | Asociar el mismo código dos veces → 409. **S15 refutó la hipótesis** de duplicado |

---

## 8. Matriz de aceptación (AC de fases 1–4)

| AC | Estado | Nota |
|---|---|---|
| AC-01 | PARCIAL | Refresh rotativo y reutilización OK; límites de login sin definir (H-16); cambio forzado no aplicado (H-23) |
| AC-02 | PARCIAL | Una instalación por tipo OK; PIN y WS fuera de alcance (fase 5/7) |
| AC-03 | CUMPLE | Pruebas existentes |
| AC-04 | PARCIAL | Checksum de EAN (H-27); generación offline pendiente de fase 5 |
| AC-05, AC-06, AC-07 | CUMPLE | Pruebas existentes |
| AC-08 | PARCIAL | Detecta lo obsoleto, pero sin camino de re-base (H-22) |
| AC-10 | PARCIAL | Céntimos exactos; overflow da 500 (H-18) |
| AC-13 | CUMPLE | Pruebas de concurrencia |
| AC-14 | CUMPLE | Pruebas de idempotencia |
| AC-15 | **NO CUMPLE** | H-01, H-21 |
| AC-16 | **NO CUMPLE** | H-02 |
| AC-17 | PARCIAL | H-29; reembolso de otro día no probado explícitamente |
| AC-20 | **NO CUMPLE** | H-03, H-04, H-05, H-13 |
| AC-21 | PARCIAL | Reenvío y ACK perdido OK; el pull no lleva stock (H-08) |
| AC-22 | **NO CUMPLE** | H-08, H-10 |
| AC-23 | **NO CUMPLE** | H-06, H-24 |
| AC-24, AC-25 | PARCIAL | Fencing OK; sin recuperación (H-14) ni generación (H-12) |
| AC-30 | **NO CUMPLE** | H-09 |
| AC-31 | PARCIAL | H-17 |
| AC-35 | PARCIAL | H-26 |

AC-09, AC-11, AC-12, AC-18, AC-19 y AC-26 a AC-34 dependen de clientes o de fases
posteriores; no se evaluaron.

---

## 9. Plan de correcciones propuesto

Cada bloque es un cambio pequeño con sus pruebas, en el orden indicado. **No se
aplicará ninguno sin autorización.**

| Orden | Bloque | Hallazgos | Tipo | Requiere ADR/contrato |
|---|---|---|---|---|
| 1 | Dinero y devoluciones: fórmula acumulativa, anulación completa, overflow 422 | H-01, H-02, H-18 | Código + pruebas | No |
| 2 | Resolución de conflictos segura: validar tipo y contenido en `VINCULAR_RECIBO` | H-03 | Código + pruebas | No (endurecimiento) |
| 3 | Robustez del push: ValidationError → conflicto, bloqueo tras conflicto, fencing sin consumir secuencia | H-04, H-05, H-11 | Código + pruebas | ADR-0003 (épocas obsoletas) para H-11 |
| 4 | Release estricto y drenado congelado | H-06, H-24 | Código + pruebas | No |
| 5 | Pull con snapshots de producto e inventario; bootstrap completo con detalles | H-08, H-10 | Código + pruebas | Posible ajuste en `contracts/ejemplos.json` |
| 6 | Excel seguro (fórmulas y Decimal) | H-09 | Código + pruebas | No |
| 7 | ADRs pendientes de fase 4, luego implementación: resolución por tipo, recuperación de transferencia (CLI), `generacion_servidor`, autoridad inicial | H-07, H-12, H-13, H-14, H-15 | ADR → código + OpenAPI | **Sí**, decisión del usuario |
| 8 | Permisos de base (migración nueva de REVOKE) | H-17 | Migración + prueba | No |
| 9 | Seguridad de login: límite de intentos y cambio forzado | H-16, H-23 | Código + pruebas | H-16 requiere confirmar alcance |
| 10 | Resto de P2 y P3 | H-19 a H-22, H-25 a H-31 | Código + pruebas | H-21 cambia contrato (ADR) |

Los bloques 1 a 6 pueden hacerse sin reabrir decisiones. El bloque 7 necesita que
el usuario apruebe las ADR antes de tocar contratos.

---

## 10. Limitaciones

- Los sondeos prueban el comportamiento observado en `0060cfd` con la app real y PostgreSQL 17 local. No se probó contra Supabase ni con red real.
- H-12, H-13, H-14, H-21, H-23 a H-26 se basan en inspección de código, no en un sondeo ejecutado. La ausencia de la funcionalidad es verificable por lectura.
- H-16 y H-19 son **hipótesis de riesgo**: el comportamiento está reproducido, pero la especificación no fija explícitamente el límite esperado.
- No se auditaron los clientes (Android no existe aún; el escritorio está en fase 6) ni el WebSocket.
- No se midió rendimiento.
- El conteo "70 operaciones / 11 sin 4xx" sale del OpenAPI exportado en esta sesión. Puede variar si cambian los routers.

---

## 11. Correcciones aplicadas (bloques 1–6)

Autorizadas por el propietario el 2026-12-07. Para cada hallazgo se escribió primero
la prueba de regresión, se comprobó que fallaba y luego se corrigió.

| Hallazgo | Estado | Cambio | Prueba de regresión |
|---|---|---|---|
| H-01 | CORREGIDO | `sales/service.py`: `importe_devolucion()` con `floor(total × acumuladas / cantidad) − ya devuelto`, calculado con la venta bloqueada | `test_ventas.py::test_devoluciones_parciales_acumuladas_cuadran_con_el_total` (5 particiones), `test_reembolso_superior_al_calculado_se_rechaza`, `test_concurrencia.py::test_devoluciones_simultaneas_de_una_linea_no_reembolsan_de_mas` |
| H-02 | CORREGIDO | La anulación exige cubrir todas las unidades pendientes; si no, 422 `ANULACION_INCOMPLETA` | `test_anulacion_debe_cubrir_todas_las_unidades_pendientes`, `test_anulacion_tras_devolucion_parcial_exige_completar_el_saldo` |
| H-18 | CORREGIDO | Subtotal por línea y total ≤ 999999999999; si no, 422 `IMPORTE_FUERA_DE_RANGO` | `test_importe_fuera_de_rango_se_rechaza_sin_error_interno` |
| H-03 | CORREGIDO | `VINCULAR_RECIBO` exige el mismo tipo y el mismo contenido canónico; si no, 409 `RECIBO_NO_EQUIVALENTE`. La auditoría guarda el error original | `test_sync.py::test_vincular_recibo_ajeno_no_oculta_la_venta`, `test_conflicto_por_venta_reenviada_se_vincula_a_su_recibo` |
| H-04 | CORREGIDO | Un `ValidationError` del contenido pasa a conflicto `PAYLOAD_INVALIDO` con los errores. Los conflictos guardan ahora `error_codigo` y `error_detalle`, que antes quedaban vacíos | `test_push_mal_formado_queda_en_conflicto_y_no_da_500` |
| H-05 | CORREGIDO | Con un conflicto abierto, el push responde `NO_PROCESADA` / `CONFLICTO_PENDIENTE` sin consumir secuencia | `test_conflicto_abierto_bloquea_secuencias_posteriores` |
| H-11 | CORREGIDO | Nuevo `ErrorAutoridad`: el fencing en push responde `NO_PROCESADA` sin recibo ni secuencia (ADR-0003 A) | `test_push_sin_autoridad_no_consume_secuencia_ni_bloquea_logout` |
| H-06 | CORREGIDO | `release` del móvil exige `secuencia_final` (422) y verifica que 1..final de su época estén `PROCESADA`, sin secuencias mayores ni conflictos (409 `SECUENCIA_INCOMPLETA`) | `test_control.py::test_drenaje_movil_a_pc_con_release_verificado`, `test_release_movil_con_conflicto_abierto_se_rechaza` |
| H-24 | CORREGIDO | En `DRENANDO_MOVIL` solo se acepta push del origen; REST → 409 | idem (`test_drenaje_movil_a_pc_con_release_verificado`) |
| **H-32 (nuevo)** · P1 | CORREGIDO | **Encontrado al corregir H-06.** El drenaje exigía la época nueva (V+1), así que las operaciones offline de la época V del móvil no se podían drenar. Además, los recibos de push guardaban la época del control y no la de la operación. Ahora el drenaje acepta `version_control − 1` y el recibo guarda la época de la operación | idem; ADR-0003 parte A |
| H-08 | CORREGIDO | Ventas, devoluciones con reingreso y todas las operaciones de inventario emiten, en el mismo grupo, `operacion_inventario` y el snapshot de cada `producto` afectado (orden UUID) | `test_pull_lleva_el_stock_resultante_de_cada_operacion` |
| H-10 | CORREGIDO | El bootstrap entrega todas las ventas de 30 días con detalles y pagos (serialización por lotes) y pagina todos los conteos abiertos | `test_bootstrap_entrega_todas_las_ventas_de_30_dias_con_detalles` (203 ventas, 1 fuera de ventana) |
| H-09 | CORREGIDO | Toda celda de texto se fuerza a cadena (`data_type="s"`) y lleva `quotePrefix` si empieza por `= + - @ \t \r`. El precio se escribe como `Decimal` | `test_documentos_reportes.py::test_excel_no_escribe_formulas_desde_texto` |
| H-15 | CORREGIDO en §12 | Redactadas ADR-0002 a ADR-0006 (`docs/decisiones/`) | — |

**Cambios de comportamiento visibles para clientes:**

- Los importes de devolución parcial usan piso acumulado. Por ejemplo, 2900 céntimos
  en 3 unidades devueltas de una en una dan 966, 967 y 967 (2900). Antes cada una
  daba 967 (2901).
- `release` desde un móvil exige `secuencia_final`. El escritorio, que siempre libera
  como PC, no se ve afectado.

El esquema OpenAPI exportado es idéntico byte a byte; solo cambian reglas del
servidor y códigos de error. El escritorio ya anula siempre la venta completa, así
que es compatible.

**Otros cambios:** la fixture `cliente_real` pasó de `test_concurrencia.py` a
`tests/integration/conftest.py` para reutilizarla. Se actualizaron dos pruebas
existentes que codificaban el comportamiento defectuoso:

- `test_devolucion_parcial_y_anulacion`: importes de redondeo antiguos.
- `test_conflicto_y_resolucion_por_recibo`: enlazaba una venta de 5 uds. con otra
  de 1 ud. Se sustituyó por el caso legítimo, la misma venta reenviada con otro ID.

**Verificación posterior:**

- Los 19 sondeos se repitieron contra el código corregido (`evidencia/sondeos_fase_01_04_tras_correcciones.txt`).
  - **Fallan 11** (S01–S05, S07, S08, S10, S11, S18, S19): los defectos ya no se
    reproducen.
  - **Siguen pasando 8:** S06, S09, S12, S13, S14, S16 y S17 son hallazgos fuera de
    los bloques 1–6; S15 era una hipótesis refutada.
- Resultado de la suite completa: ver `docs/estado_implementacion.md`.

**Pendiente:**

- **Bloque 7:** H-07, H-12, H-13 y H-14. Depende de que el propietario apruebe las
  ADR-0002, 0003 (partes B y C), 0004 y 0006.
- **Bloques 8–10:** H-16, H-17, H-19 a H-23, H-25 a H-31.

---

## 12. Correcciones aplicadas (bloques 7–10)

El 2026-12-08 el propietario pidió terminar todo sin nuevas consultas («termina todo
de una vez»). Las preguntas abiertas de las ADR se resolvieron con la opción
recomendada en cada una y quedaron registradas en su sección «Resolución». Las ADR
pasaron a *Aceptada*.

| Hallazgo | Estado | Cambio | Prueba de regresión |
|---|---|---|---|
| H-07 | CORREGIDO | El login no asigna autoridad. `POST /control/activate-inicial` para PC y móvil; el móvil exige `cursor_aplicado` ≥ cursor central. Con `UNASSIGNED`, toda mutación → 409 `SIN_AUTORIDAD` (ADR-0006, con ajuste: la PC también activa de forma explícita) | `test_adr_autoridad.py`: `test_login_no_asigna_autoridad`, `test_push_movil_sin_activar_no_consume_secuencia`, `test_activacion_inicial_movil_exige_bootstrap_y_es_idempotente` |
| H-12 | CORREGIDO | Cabecera `X-Generacion-Servidor` y campo `generacion_servidor` en push y control; `GENERACION_OBSOLETA` como fencing; CLI `restauracion-nueva-generacion` (ADR-0004) | `test_generacion_distinta_con_misma_epoca_se_rechaza`, `test_push_con_generacion_obsoleta_no_consume_secuencia_y_reenvio_devuelve_recibo`, `test_cli_nueva_generacion_revoca_sesiones` |
| H-13 | CORREGIDO | `REGISTRAR_RECONCILIADA` (recibo propio con `id_resolucion`, contenido original para ventas/entradas) y `DECLARAR_NO_OCURRIDA` (con confirmación para ventas/entradas); auditoría con el contenido original (ADR-0002) | `test_venta_en_conflicto_por_stock_se_reconcilia_tras_corregir_stock`, `test_declarar_venta_no_ocurrida_exige_confirmacion`, `test_categoria_en_conflicto_se_registra_con_contenido_corregido`, `test_pc_no_resuelve_conflictos_del_movil` |
| H-14 | CORREGIDO | `POST /control/cancel` en `PREPARANDO_DESTINO`/`DRENANDO_MOVIL` (etapa `CANCELADA`, época +1); CLI `control-reasignar` con `--confirmar` (ADR-0003 B) | `test_pc_cancela_transferencia_preparando_destino`, `test_movil_cancela_drenaje_y_conserva_autoridad`, `test_no_se_cancela_con_origen_liberado`, `test_cli_reasigna_transferencia_atascada` |
| H-15 | CORREGIDO | ADR-0002 a 0006 aceptadas con resolución documentada | — |
| H-16 | CORREGIDO | Tabla `intentos_login` (clave de usuario con SHA-256, sin texto en claro, y por IP); 5 fallos por usuario o 20 por IP → 429 `DEMASIADOS_INTENTOS` con `Retry-After`, 1 min duplicando hasta 15 min | `test_auth_catalogo.py::test_login_bloqueado_tras_fallos_sin_revelar_usuario` |
| H-17 | CORREGIDO | Migración `7c2e9a41b5d3`: `REVOKE DELETE` en todas las tablas para `motostock_app`; `REVOKE UPDATE` también en `operaciones_inventario` y `devoluciones`. Downgrade restaura los permisos previos | `test_esquema.py::test_rol_runtime_sin_delete_y_append_only_sin_update`, `test_rol_runtime_no_puede_borrar_ventas_ni_recibos`; upgrade/downgrade/re-upgrade en el fixture de sesión |
| H-19 | CORREGIDO | En REST la `fecha` no puede desviarse más de 10 min del servidor (422 `FECHA_FUERA_DE_TOLERANCIA`); se comprueba **después** del recibo para que un reintento tardío devuelva su resultado. El push offline conserva la fecha del dispositivo | `test_correcciones_p2_p3.py::test_venta_online_con_fecha_fuera_de_tolerancia` |
| H-20 | CORREGIDO | La PC puede cerrar sesión con el control (no tiene pendientes offline); el móvil con permiso offline sigue bloqueado | `test_logout_pc_conserva_control_y_movil_con_permiso_no_sale`, `test_logout_movil_con_permiso_offline_bloqueado` |
| H-21 | CORREGIDO | Una línea puede aparecer dos veces con distinto `reingresa_stock`; el acumulado de piso avanza dentro de la misma devolución | `test_devolucion_separa_aptas_y_danadas_de_una_linea` |
| H-22 | CORREGIDO | Registrar la cuenta de un producto fija su base vigente (`stock_esperado`, `version_stock`); una venta posterior sigue invalidando la confirmación | `test_conteo_se_rebasa_al_volver_a_contar_y_ajuste_determinista` |
| H-23 | CORREGIDO | Con `debe_cambiar_password`, todo responde 403 `CAMBIO_PASSWORD_REQUERIDO` salvo `me`, `logout` y `change-password` | `test_password_temporal_solo_permite_cambiarla` |
| H-25 | CORREGIDO | ID del ajuste de conteo = UUIDv5 del ID del conteo | idem H-22 |
| H-26 | CORREGIDO | Todas las operaciones declaran el modelo `ErrorRespuesta` (401/403/404/409/422/429). **Además** (no estaba en el informe): los errores de schema respondían `{"detail": …}`; ahora usan el sobre uniforme `VALIDACION_FALLIDA` | `test_openapi_declara_error_uniforme_en_todas_las_operaciones`, `test_error_de_schema_usa_el_sobre_uniforme` |
| H-27 | CORREGIDO | `formato` como enum; checksum GS1 para EAN-13/EAN-8/UPC-A; equivalencia UPC-A ↔ EAN-13 en unicidad y búsqueda | `test_codigos_validan_checksum_y_equivalencia_upc_ean`; vectores en `contracts/vectores_compartidos.json` |
| H-28 | CORREGIDO | Prorrateo en aritmética entera; desempate por UUID del producto de la línea | `tests/unit/test_vectores_compartidos.py` (incluye invariancia al orden) |
| H-29 | CORREGIDO | Campo `ventas_anuladas`; la anulada sigue en el bruto y su reembolso resta el mismo día | `test_reporte_cuenta_ventas_anuladas`, `test_reporte_ventas_diarias_y_reembolso_de_otro_dia` |
| H-30 | CORREGIDO | Validador común: se quitan solo CR/LF/TAB de los extremos en todos los DTO de código | idem H-27 |
| H-31 | CORREGIDO | Productos bloqueados en orden de UUID en ventas, devoluciones, entradas, salidas, ajustes, reversas y conteos | suite de concurrencia (sin interbloqueos) |

**Pruebas existentes modificadas** porque codificaban el comportamiento anterior:

- `test_logout_bloqueado_con_control` → sustituida por las dos de H-20.
- `test_reporte_ventas_diarias_y_reembolsos`: registraba por REST una venta con
  fecha de enero (H-19 lo impide). Ahora la venta entra por push offline y el
  reembolso se hace hoy; la prueba cubre además AC-17 (reembolso de otro día, neto
  negativo).
- Helpers de prueba (`apoyo.py`): el login activa la autoridad inicial como haría el
  cliente, y las cabeceras y operaciones llevan la generación.

**Contrato:** `contracts/openapi.json` reexportado, `contracts/ejemplos.json`
ampliado y validado por `tests/unit/test_contrato_ejemplos.py`, cambios listados en
`contracts/CHANGELOG.md`. El escritorio se adaptó (cabecera de generación persistida
en el diario, activación inicial tras el login, cancelación de transferencias,
logout con control) y su E2E contra la API real pasa.

**Dictamen tras §12:** sin hallazgos abiertos de esta auditoría. Las fases 1–4 quedan
**LISTAS_PARA_REVISIÓN**; solo el propietario puede aprobarlas.

