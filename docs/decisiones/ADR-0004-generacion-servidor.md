# ADR-0004 — Contrato de `generacion_servidor`

- **Estado:** Aceptada el 2026-12-08. El propietario pidió terminar todo sin nuevas consultas; se adoptaron las opciones recomendadas en esta ADR. Implementada.
- **Fecha:** 2026-12-07
- **Origen:** auditoría de fases 1–4, hallazgo H-12; decisión aprobada D13.
- **Ámbito:** cabeceras REST comerciales, sobre de push, `/control/*`, procedimiento de restauración.

## Contexto

D13 y `docs/07` piden un UUID de generación del servidor, además del contador de
época. Sirve para que, tras restaurar un backup, una época numérica recuperada no
vuelva a ser válida por accidente. Según `docs/07`, el backend debía definir esta
cabecera o campo en el OpenAPI **antes de implementar la fase 4**.

Hoy `control_operativo.generacion_servidor` existe y se devuelve en login, control,
bootstrap y estado de sync, pero **no se valida en ninguna mutación**.

## Decisión

1. **REST comercial:** nueva cabecera obligatoria `X-Generacion-Servidor: <uuid>` junto a
   `Idempotency-Key` y `X-Control-Version` (D11).
2. **Push:** nuevo campo obligatorio `generacion_servidor` en cada `OperacionPush`, y
   en los cuerpos de `/control/request`, `/control/release` y `/control/activate`.
3. **Validación:** `validar_autoridad` compara la generación con la vigente. Si no
   coincide, responde con `ErrorAutoridad` y el código `GENERACION_OBSOLETA` (409).
   - En push, la respuesta es `NO_PROCESADA` sin recibo, como cualquier rechazo de
     fencing (ADR-0003).
   - La consulta del recibo sigue ocurriendo **antes** del fencing: el reenvío de
     una operación ya aceptada devuelve su recibo aunque la generación haya cambiado.
4. **Hash de idempotencia:** el hash de la operación **no** incluye la generación.
   Así, una operación conciliada tras restaurar conserva su identidad de contenido.
5. **Restauración:** se añade el comando `motostock-admin restauracion nueva-generacion`,
   solo en una base aislada y validada. El comando:
   - genera un UUID nuevo;
   - pone `version_control += 1` y el control en `UNASSIGNED`;
   - revoca todas las sesiones;
   - registra auditoría.

   Los clientes tienen que volver a autenticarse y a hacer bootstrap (ADR-0006).
   Sus operaciones de la generación anterior quedan para conciliación manual
   (ADR-0003 C).

## Compatibilidad

El contrato v1 todavía no está publicado. El escritorio está en desarrollo (fase 6)
y Android no existe aún, así que el cambio se hace como obligatorio y sin periodo
de transición. El escritorio ya recibe la generación en el login; tendrá que
persistirla y enviarla.

## Consecuencias

- OpenAPI regenerado, `contracts/ejemplos.json` actualizado y DTOs de Dart y Kotlin
  regenerados.
- Pruebas exigidas:
  - Misma época con generación distinta → 409 sin efecto, tanto en REST como en push.
  - Reenvío de una operación con recibo tras cambiar la generación → devuelve el
    recibo.
  - El comando de restauración invalida las sesiones.

## Resolución (2026-12-08)

Implementado tal como se propuso: cabecera `X-Generacion-Servidor`, campo
`generacion_servidor` en push y en los cuerpos de control, `GENERACION_OBSOLETA`
como rechazo de fencing (sin recibo en push), hash sin la generación, y el CLI
`python -m app.cli restauracion-nueva-generacion --motivo … --confirmar`.
Pruebas: `backend/tests/integration/test_adr_autoridad.py` (sección ADR-0004).
