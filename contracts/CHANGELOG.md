# Cambios del contrato v1

El contrato v1 no está publicado (no hay clientes en producción). Los cambios se
aplican sin periodo de transición, cada uno respaldado por una ADR. `openapi.json` se
exporta de la app real con `make backend-openapi`; `ejemplos.json` lo valida
`backend/tests/unit/test_contrato_ejemplos.py`.

## 1.2 — 2026-12-07 (fase 7, WebSocket)

| Cambio | Tipo | ADR |
|---|---|---|
| Endpoint `/api/v1/ws` implementado: handshake Bearer, `ping`/`pong`, códigos de cierre 4000/4001/4401/4403/4408/1008/1009 | Nuevo | ADR-0007 |
| `scanner.started` (servidor → PC) con `operacion_cliente_id`, `contexto`, `estado`, `vence_en` | Nuevo | ADR-0007 |
| Catálogo de códigos del evento `error` | Nuevo | ADR-0007 |
| `products.updated`/`inventory.updated` con `completo` cuando se truncan los IDs | Nuevo | ADR-0007 |

## 1.1 — 2026-12-08 (auditoría de fases 1–4, bloques 7–10)

| Cambio | Tipo | ADR / hallazgo |
|---|---|---|
| Cabecera obligatoria `X-Generacion-Servidor` en mutaciones REST comerciales | Rompe | ADR-0004, H-12 |
| Campo obligatorio `generacion_servidor` en cada operación de push y en `/control/request`, `/control/release`, `/control/activate` | Rompe | ADR-0004 |
| Código `GENERACION_OBSOLETA` (409); en push, `NO_PROCESADA` sin recibo | Nuevo | ADR-0004 |
| El login ya no asigna autoridad; `POST /control/activate-inicial` (PC y móvil) | Rompe | ADR-0006, H-07 |
| `POST /control/cancel` (etapas `PREPARANDO_DESTINO` y `DRENANDO_MOVIL`); etapa `CANCELADA` | Nuevo | ADR-0003 B, H-14 |
| `release` del móvil exige `secuencia_final` verificada | Rompe (semántica) | ADR-0003 A, H-06 |
| `accion` de resolución: `REGISTRAR_RECONCILIADA`, `DECLARAR_NO_OCURRIDA`; respuesta `ResolucionRespuesta` | Compatible | ADR-0002, H-13 |
| `formato` de código como enum (`EAN_13`, `EAN_8`, `UPC_A`, `UPC_E`, `CODE_128`, `CODE_39`, `ITF`, `CODABAR`) con checksum GS1 | Rompe | H-27 |
| Devolución: una línea puede repetirse con distinto `reingresa_stock` (aptas/dañadas) | Compatible | H-21 |
| `fecha` de mutaciones REST limitada a ±10 min del servidor (`FECHA_FUERA_DE_TOLERANCIA`) | Rompe (semántica) | H-19 |
| Login: 429 `DEMASIADOS_INTENTOS` con `Retry-After` | Nuevo | H-16 |
| Sesión con contraseña temporal: 403 `CAMBIO_PASSWORD_REQUERIDO` salvo `me`, `logout`, `change-password` | Nuevo | H-23 |
| Logout de PC permitido con control; móvil con permiso offline sigue bloqueado | Semántica | H-20 |
| Errores de schema con el sobre uniforme `VALIDACION_FALLIDA` (antes `{"detail": …}`) | Rompe | H-26, AC-35 |
| Reporte diario: campo `ventas_anuladas` | Compatible | H-29 |
| Código reservado `BOOTSTRAP_REQUERIDO` (pull con cursor purgado; no se emite aún) | Reservado | ADR-0005 |
