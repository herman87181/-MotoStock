# Decisiones de arquitectura (ADR)

Cada decisión técnica relevante se registra aquí antes o junto con su implementación.
Formato: `ADR-NNNN-titulo-corto.md`, con estado (`Propuesta`, `Aceptada`, `Rechazada`,
`Sustituida`), contexto, decisión, consecuencias y referencias.

No se reabren decisiones aprobadas del propietario sin una ADR que explique el
conflicto y la propuesta. Las decisiones de detalle del MVP que no cambian alcance
pueden validarse localmente y documentarse aquí.

| ADR | Tema | Estado |
|---|---|---|
| [ADR-0001](ADR-0001-versiones-fase-0.md) | Versiones de Python, PostgreSQL, Flutter y Android | Aceptada para fase 0 |
| [ADR-0002](ADR-0002-resolucion-conflictos-por-tipo.md) | Resolución de conflictos de sincronización por tipo | Aceptada, implementada |
| [ADR-0003](ADR-0003-transferencia-cancelada-y-epocas-obsoletas.md) | Drenaje, transferencia cancelada y épocas obsoletas | Aceptada (A y B implementadas) |
| [ADR-0004](ADR-0004-generacion-servidor.md) | Contrato de `generacion_servidor` | Aceptada, implementada |
| [ADR-0005](ADR-0005-retencion-recibos-y-cambios.md) | Retención de recibos, resultados y cambios | Aceptada |
| [ADR-0006](ADR-0006-asignacion-inicial-de-autoridad.md) | Asignación inicial de autoridad | Aceptada con ajuste, implementada |
| [ADR-0007](ADR-0007-detalles-transporte-websocket.md) | Detalles del transporte WebSocket (heartbeat, límites, cierres, errores) | Aceptada, implementada |
