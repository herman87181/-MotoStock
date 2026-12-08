# ADR-0003 — Drenaje, transferencia cancelada y operaciones de época obsoleta

- **Estado:** Aceptada el 2026-12-08. El propietario pidió terminar todo sin nuevas consultas; se adoptaron las opciones recomendadas en esta ADR. Partes A y B implementadas; la parte C es responsabilidad de los clientes.
- **Fecha:** 2026-12-07
- **Origen:** auditoría de fases 1–4: H-06, H-11, H-14 y H-24, más el defecto de
  drenaje encontrado al corregirlos.
- **Ámbito:** `control_operativo`, `/control/*`, `/sync/push`, CLI de administración.

## Contexto

`docs/10` exige, antes de la fase 4, un protocolo de recuperación de
transferencias canceladas. `docs/07` fija estas reglas:

- No hay TTL.
- No se reasigna la autoridad automáticamente.
- Solo se cancela si el servidor prueba que la etapa es segura.
- Las operaciones de una época antigua se conservan para conciliación manual y no
  se aceptan automáticamente.

Al corregir H-06 apareció un defecto más. `solicitar_transferencia` incrementa
`version_control` (V → V+1), pero el drenaje solo aceptaba operaciones con V+1. Las
operaciones que el móvil registró offline con su época V **no se podían drenar**.
Además, los recibos de push guardaban la época del control y no la de la
operación, lo que rompía el conteo de secuencias.

## Decisión

### A. Drenaje y fencing (implementado)

1. En `TRANSFERRING / DRENANDO_MOVIL` el servidor acepta **solo push** del móvil
   origen con la época `version_control − 1`, que es la del móvil antes de la
   solicitud. Las escrituras REST, incluidas las del origen, responden 409
   `TRANSFERENCIA_EN_CURSO` (H-24).
2. Un recibo de push guarda la época de la operación. Las secuencias se cuentan por
   (dispositivo, época).
3. Un rechazo de fencing en push (`SIN_AUTORIDAD`, `CONTROL_VERSION_OBSOLETA`,
   `TRANSFERENCIA_EN_CURSO`) responde `NO_PROCESADA`. **No guarda recibo ni
   consume secuencia**, y la operación sigue en la cola del cliente (H-11). Es
   distinto de un conflicto comercial, que sí se guarda y bloquea la cola.
4. `release` desde un móvil exige `secuencia_final`. El servidor verifica bajo el
   mismo lock tres condiciones:
   - Las secuencias `1..secuencia_final` de la época tienen recibo `PROCESADA`
     (los conflictos resueltos cuentan).
   - No hay ninguna secuencia mayor que la declarada.
   - No hay conflictos abiertos.

   Ya no basta `sin_pendientes` (H-06).

La época de origen se deriva de `version_control − 1`, porque la solicitud
incrementa exactamente en 1. **Propuesta complementaria:** añadir la columna
`control_operativo.version_origen` en una migración, para no depender de esa
derivación si en el futuro otra transición incrementa la época.

### B. Cancelación de transferencia (pendiente)

| Situación | Quién cancela | Condición de seguridad | Resultado |
|---|---|---|---|
| PC→móvil, `PREPARANDO_DESTINO` (el móvil no activó) | PC por REST `POST /control/cancel`, o CLI | La PC no opera offline, así que no hay escrituras pendientes del origen | `DESKTOP_ACTIVE` para la PC con época nueva (+1). Un `activate` tardío del móvil falla por versión |
| Móvil→PC, `DRENANDO_MOVIL` (el móvil no liberó) | Solo el móvil origen por REST, que confirma el nuevo estado | El móvil descongela su estado local antes de enviar | `MOBILE_ACTIVE` con época nueva. El móvil reenvía primero las operaciones con estado incierto usando el sobre antiguo: el recibo se consulta antes del fencing. Luego vuelve a sellar con la nueva época solo las rechazadas por fencing, que nunca tuvieron recibo |
| Móvil→PC, `ORIGEN_LIBERADO` | No se cancela | El móvil ya liberó de forma durable | La PC activa. Si la PC se perdió, se aplica el procedimiento de dispositivo perdido |
| Cualquiera, dispositivo perdido o atascado | Solo CLI `motostock-admin transferencia cancelar --motivo` | Advertir de pendientes irrecuperables y exigir confirmación explícita | Época nueva, autoridad al dispositivo indicado. Auditoría con actor `ADMIN` |

### C. Operaciones de época obsoleta (pendiente)

El cliente conserva las operaciones rechazadas por fencing y las muestra como
"pendientes de otra época". No se aceptan automáticamente. Cuando el dispositivo
vuelve a tener autoridad, el propietario decide para cada una:

- Volver a sellarla con la época vigente. Es posible porque nunca tuvo recibo.
- Declararla no ocurrida, con las mismas reglas que ADR-0002.

## Consecuencias

- **Contrato:** `secuencia_final` sigue siendo opcional en el schema, porque la PC no
  la envía, pero el servidor la exige al móvil. Hay que documentarlo en `docs/05` y en
  los ejemplos. `/control/cancel` es un endpoint nuevo y requiere aprobación del
  contrato.
- Las pruebas de la parte A ya están en `tests/integration/test_control.py` y
  `test_sync.py`.
- La parte B requiere pruebas de respuesta perdida en cada etapa y de `activate`
  tardío tras cancelar (AC-23 y AC-24).

## Preguntas para el propietario

1. ¿Se aprueba el endpoint `/control/cancel` con las condiciones de la tabla, o solo
   el CLI de administrador?
2. ¿Se añade la columna `version_origen`, o basta la derivación documentada?

## Resolución (2026-12-08)

1. **`/control/cancel`:** aprobado, limitado a `PREPARANDO_DESTINO` (cancela la PC
   origen) y `DRENANDO_MOVIL` (cancela el móvil origen). `ORIGEN_LIBERADO` responde
   409 `CANCELACION_NO_SEGURA`. La etapa queda `CANCELADA` y la época sube en 1, así
   que un `activate` tardío falla. Para lo demás (dispositivo perdido, transferencia
   atascada tras liberar) existe el CLI
   `python -m app.cli control-reasignar --dispositivo <id>|--sin-asignar --motivo … --confirmar`,
   auditado con actor `ADMIN`; sin `--confirmar` no cambia nada.
2. **Columna `version_origen`:** no se añade. Basta la derivación documentada
   (`version_control − 1`), porque solo `solicitar_transferencia` deja el control en
   `TRANSFERRING` y siempre incrementa en exactamente 1.

Pruebas: `backend/tests/integration/test_adr_autoridad.py` (sección ADR-0003 B) y
`test_control.py`.
