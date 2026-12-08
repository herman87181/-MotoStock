# ADR-0005 — Retención de recibos, resultados y cambios de sincronización

- **Estado:** Aceptada el 2026-12-08. El propietario pidió terminar todo sin nuevas consultas; se adoptaron las opciones recomendadas en esta ADR. Sin código nuevo; `BOOTSTRAP_REQUERIDO` documentado como reservado en `contracts/CHANGELOG.md`.
- **Fecha:** 2026-12-07
- **Origen:** auditoría de fases 1–4, hallazgo H-15. `docs/10` exige definir la retención de resultados antes de la fase 4.
- **Ámbito:** `operaciones_sincronizacion`, `cambios_sincronizacion`, pull.

## Contexto

Los recibos (`operaciones_sincronizacion`) guardan el contenido, el hash y el
resultado de cada operación. Sirven para tres cosas:

- **Idempotencia:** el mismo ID con el mismo contenido produce un solo efecto,
  aunque llegue meses después de un ACK perdido.
- **Verificar la liberación:** comprobar las secuencias de una época al liberar el
  control.
- **Conciliación.**

Los cambios (`cambios_sincronizacion`) alimentan el pull incremental. El volumen
esperado es pequeño: un negocio, dos dispositivos y del orden de cientos de
operaciones al día.

## Decisión

1. **Recibos:** se conservan **indefinidamente** en el MVP, sin purga. Purgarlos
   rompería la garantía de efecto único ante un reenvío tardío, y la tabla crece del
   orden de 10⁵ filas al año.
2. **Resultados:** el recibo conserva el `resultado` tal como se respondió, para
   devolver exactamente lo mismo en un reintento. No se recalcula.
3. **Cambios:** se conservan indefinidamente en el MVP. Queda definido desde ya el
   mecanismo para una purga futura:
   - el servidor guarda `cursor_minimo_retenido`;
   - un pull con `cursor < cursor_minimo_retenido` responde 409
     `BOOTSTRAP_REQUERIDO`;
   - el cliente rehace el bootstrap sin perder sus pendientes.

   Implementar la purga requerirá otra ADR con métricas reales.
4. **Revisión:** se reevalúa si la base supera el 50 % del límite del plan contratado
   o si las tablas pasan de 1 millón de filas.
5. **Lo que nunca se purga:** la auditoría, las ventas, los pagos, las devoluciones
   y los movimientos (append-only, RN-85).

## Consecuencias

- No hay código nuevo ahora. Hay que documentar `BOOTSTRAP_REQUERIDO` en
  `docs/05` como código reservado.
- La restricción única `ux_operaciones_sync_secuencia` (dispositivo, época, secuencia) ya existe y sostiene la
  verificación de `release` (ADR-0003).
- El backup semanal incluye estas tablas, por lo que la RPO no cambia.

## Resolución (2026-12-08)

Se conserva todo indefinidamente en el MVP. La revisión se dispara con las métricas
del punto 4.
