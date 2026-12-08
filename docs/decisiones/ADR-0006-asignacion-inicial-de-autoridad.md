# ADR-0006 — Asignación inicial de autoridad

- **Estado:** Propuesta (pendiente de aprobación del propietario).
- **Fecha:** 2026-12-07
- **Origen:** auditoría de fases 1–4, hallazgo H-07; decisión aprobada D05 e invariante I3.
- **Ámbito:** `auth.login`, `validar_autoridad`, `/control/*`, bootstrap.

## Contexto

D05 fija dos reglas:

- "El primer móvil recibe autoridad tras bootstrap".
- "Si la PC es primera, puede recibir autoridad online inicial mientras el móvil no
  tiene permiso".

El invariante I3 de `docs/07` añade que el móvil solo escribe offline con un permiso
de época persistido y con un bootstrap y cursor consistentes.

Hoy, con el control en `UNASSIGNED`, el **login** de cualquier dispositivo y la
**primera mutación** (`validar_autoridad`) asignan la autoridad de inmediato. Un
móvil recién instalado recibe `MOBILE_ACTIVE` sin haber hecho bootstrap (sondeo S06).

## Decisión

1. **El login no asigna autoridad.** Solo devuelve el estado del control.
2. **PC primera:** la primera mutación comercial REST de la PC con el control en
   `UNASSIGNED` le asigna `DESKTOP_ACTIVE` y una época nueva en la misma
   transacción. Es el comportamiento actual de `validar_autoridad`, restringido a
   dispositivos `DESKTOP`.
3. **Móvil primero:** se añade el flujo explícito `POST /control/activate-inicial`.
   - Cuerpo: `{cursor_aplicado, generacion_servidor}` (ADR-0004).
   - Solo procede con el control en `UNASSIGNED` y si `cursor_aplicado` es mayor o
     igual que el cursor del bootstrap entregado.
   - El servidor asigna `MOBILE_ACTIVE` con una época nueva.
   - El móvil persiste el permiso de forma durable antes de habilitar el modo
     offline.
   - Si se pierde la respuesta, el móvil consulta `/control/status`; no asume el
     permiso.
4. **Sin escrituras sin autoridad:** con el control en `UNASSIGNED`, una mutación de
   un móvil responde 409 `SIN_AUTORIDAD` (fencing, sin recibo).

## Alternativas descartadas

- **Asignar en el login a cualquiera:** viola D05 e I3.
- **Asignar al móvil en el bootstrap (`GET`):** un GET con efecto de autoridad no es
  idempotente ni explícito, y una respuesta perdida dejaría al servidor creyendo que
  el móvil tiene un permiso que el móvil no persistió.

## Consecuencias

- **Contrato:** endpoint nuevo `/control/activate-inicial`. El login deja de cambiar
  el control.
- **Pruebas a ajustar:** las que hoy obtienen autoridad del móvil con el primer
  login (`test_sync.py`, `test_control.py` y los sondeos) deben hacer bootstrap y
  activación inicial.
- **Pruebas nuevas:**
  - Login móvil → control sigue `UNASSIGNED`.
  - Mutación del móvil sin activar → 409.
  - Activación con cursor viejo → 409.
  - Activación repetida tras perder la respuesta → idempotente.
