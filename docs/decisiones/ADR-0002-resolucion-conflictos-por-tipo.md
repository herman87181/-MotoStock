# ADR-0002 — Resolución de conflictos de sincronización por tipo

- **Estado:** Aceptada el 2026-12-08. El propietario pidió terminar todo sin nuevas consultas; se adoptaron las opciones recomendadas en esta ADR. Implementada.
- **Fecha:** 2026-12-07
- **Origen:** auditoría de fases 1–4, hallazgos H-03 y H-13 (`docs/auditorias/FASE_01_04_AUDITORIA.md`).
- **Ámbito:** `POST /sync/conflicts/{id}/resolve`, `ResolucionEntrada`, servicio `sync`.

## Contexto

`docs/10` exige cerrar los schemas de resolución por tipo antes de la fase 4.
`docs/07` § Resolución manual fija tres salidas posibles:

1. Si la operación ya existe en el servidor, **vincular** su recibo.
2. Si no existe, **registrar una operación reconciliada**, sin doble cobro ni doble
   stock, con un ID de resolución nuevo y referencia al original.
3. Si la operación no ocurrió realmente, **registrar la cancelación justificada**
   sin borrar evidencia.

En todos los casos hay que respetar la regla "nunca descartar una venta físicamente
realizada".

Hoy solo existe `VINCULAR_RECIBO`. Hasta la corrección de auditoría, aceptaba
cualquier recibo procesado: un conflicto de venta se podía "resolver" con el
recibo de una entrada, y la venta desaparecía (H-03). Además, un conflicto por
stock insuficiente, el caso más frecuente, no tenía salida: la cola del móvil
quedaba bloqueada para siempre (H-05 la bloquea a propósito, D03).

## Decisión

`accion` pasa a ser un enum cerrado. Para cada acción se define qué `datos` admite
y a qué tipos se aplica.

| Acción | Tipos de operación | `datos` | Efecto |
|---|---|---|---|
| `VINCULAR_RECIBO` | todos | `{recibo_id}` | El recibo debe ser del mismo dispositivo, estar `PROCESADA`, ser del **mismo tipo** y tener el **mismo contenido canónico** (JSON ordenado). La época puede diferir. El original copia el resultado. **Ya implementado** en la corrección de H-03. |
| `REGISTRAR_RECONCILIADA` | `REGISTRAR_VENTA`, `ENTRADA` | `{}` | Reejecuta el **contenido original sin cambios** (misma venta, mismas líneas y pagos, mismo ID de entidad) bajo la autoridad vigente, con `validar_precio=False`. Si el stock sigue sin alcanzar, la respuesta es 409. El propietario debe antes registrar un conteo o ajuste justificado por REST: no hay autoajuste (D03). |
| `REGISTRAR_RECONCILIADA` | catálogo y conteos | `{contenido}` | Ejecuta un contenido corregido del mismo tipo, validado con el schema del tipo. Se usa, por ejemplo, para una versión esperada obsoleta o un nombre duplicado. |
| `DECLARAR_NO_OCURRIDA` | todos | `{}` | Marca el original como resuelto sin efecto comercial. Exige `motivo` y queda en auditoría con `valor_anterior` completo. Para `REGISTRAR_VENTA` y `ENTRADA` exige además `confirmar_sin_efecto_fisico: true`, porque "no descartar una venta física" se aplica a ventas que sí ocurrieron; aquí es el propietario quien declara que no ocurrió. |

Reglas comunes:

- La resolución es una transacción atómica bajo el lock de control. Solo puede
  resolver la autoridad vigente; hoy además tiene que ser el mismo dispositivo que
  generó el conflicto.
- `id_resolucion` es idempotente. Si se reenvía con el mismo contenido, se
  devuelve el mismo resultado.
- El original nunca se sobrescribe. `estado` pasa a `PROCESADA`, se rellenan
  `resolucion_id` y `resuelto_en`, y `resultado` recibe el resultado reconciliado.
  La secuencia queda contabilizada para `release` (ver ADR-0003).
- La operación reconciliada emite sus cambios al cursor en un grupo propio, para que
  el móvil actualice base y cola mediante pull.

## Alternativas descartadas

- **Last-write-wins o autoajuste de stock:** prohibido por D03 y `docs/07`.
- **Permitir que una venta en conflicto se reemplace por contenido corregido (otras
  cantidades):** una venta física no cambia de cantidades. Si el conteo real
  difiere, se corrige con un ajuste y la venta se registra tal como ocurrió.

## Consecuencias

- **Contrato:** el enum `accion` se amplía. Es un cambio compatible para clientes
  que solo usan `VINCULAR_RECIBO`. Hay que regenerar el OpenAPI y añadir ejemplos
  por acción en `contracts/ejemplos.json`.
- **Pruebas exigidas** (`docs/07`: "probar que no duplica"):
  - Reintento de la resolución, con y sin respuesta perdida.
  - `REGISTRAR_RECONCILIADA` con stock todavía insuficiente → 409.
  - Una venta reconciliada cuenta una sola vez en pull y en el reporte diario.
  - `DECLARAR_NO_OCURRIDA` sin confirmación → 422.

## Preguntas para el propietario

1. ¿La PC puede gestionar conflictos del móvil cuando el móvil está online y tiene
   la autoridad? `docs/09` dice "Consulta/gestión online autorizada" para la PC.
   La propuesta es **no**: solo la autoridad vigente resuelve, y el móvil lo hace
   online.
2. ¿`DECLARAR_NO_OCURRIDA` para ventas se acepta, o se prefiere exigir siempre
   registrar la venta y anularla después? La segunda opción deja más rastro, pero
   mueve stock dos veces.

## Resolución (2026-12-08)

1. **PC y conflictos del móvil:** no. Solo resuelve la autoridad vigente y en el
   mismo dispositivo que generó el conflicto; para otro dispositivo el conflicto no
   existe (404).
2. **`DECLARAR_NO_OCURRIDA` para ventas:** se acepta con
   `confirmar_sin_efecto_fisico: true`; queda en auditoría con el contenido original
   completo en `valor_anterior`.

Implementación: `backend/app/modules/sync/service.py` (`resolver_conflicto`).
`REGISTRAR_RECONCILIADA` crea un recibo propio con `id_resolucion` bajo la época
vigente; reenviar la misma resolución devuelve el mismo resultado sin doble efecto.
Pruebas: `backend/tests/integration/test_adr_autoridad.py` (sección ADR-0002).
