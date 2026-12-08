# ADR-0007 — Detalles del transporte WebSocket

- **Estado:** Aceptada (decisión de detalle del MVP; no cambia el alcance)
- **Fecha:** 2026-12-07
- **Referencias:** `docs/06_websocket.md`, `docs/08_seguridad_infra.md`, fase 7

## Contexto
`docs/06` fija el sobre, los eventos, la máquina de estados del escáner y pide
heartbeat, timeout, límite de 16 KiB, rate limit y revalidación de sesión, pero no
fija los valores concretos, los códigos de cierre ni el mensaje de heartbeat. Los
clientes Flutter y Kotlin necesitan esos valores para implementar reconexión.

## Decisión
1. **Handshake:** `Authorization: Bearer <access_token>` en la petición de upgrade.
   El servidor acepta el upgrade y, sin token o con token/sesión inválidos, cierra con **4401**
   (así el cliente ve el código y no un 403 HTTP); con contraseña
   temporal pendiente, **4403**. El token nunca va en la URL.
2. **Heartbeat:** el cliente envía `{"version":1,"evento":"ping","id_evento":…,"datos":{}}`
   como mucho cada 30 s; el servidor responde `pong` con
   `datos.id_evento_referencia`. Sin mensajes durante 90 s se cierra con **4408**.
   El cliente reconecta con backoff exponencial con jitter (1 s → 30 s).
3. **Límites:** mensaje de texto ≤ 16 KiB (si no, cierre **1009**); binario, cierre
   **1008**. Cubeta de 30 mensajes con recarga de 10/s: el exceso recibe
   `error DEMASIADOS_MENSAJES` y 20 excesos cierran con **1008**.
4. **Revalidación:** la sesión se revalida contra la base cada 30 s de tráfico; el
   logout, la revocación del dispositivo y el cambio de contraseña cierran al instante
   con `session.revoked` (motivo genérico `SESION_NO_VIGENTE`) y código **4001**.
   Una conexión nueva del mismo dispositivo cierra la anterior con **4000**.
5. **Errores:** evento `error` con `codigo`, `mensaje` e `id_evento_referencia`.
   Códigos: `MENSAJE_INVALIDO`, `EVENTO_DESCONOCIDO`, `DATOS_INVALIDOS`,
   `DEMASIADOS_MENSAJES`, `SOLO_PC`, `SOLO_MOVIL`, `SIN_VINCULO`, `SIN_AUTORIDAD`,
   `SESION_REQUERIDA`, `SESION_NO_EXISTE`, `SESION_CERRADA`, `SESION_VENCIDA`,
   `SESION_NO_ACTIVA`, `REANUDACION_PENDIENTE`, `CONTEXTO_DISTINTO`,
   `LECTURA_INVALIDA`, `EVENTO_CONFLICTO`, `EVENTO_NO_EXISTE`, `DESTINO_NO_CONECTADO`,
   `ERROR_INTERNO`.
6. **Sesión de escaneo:** dura 30 min. `scanner.start` sin `sesion_id` cierra las
   abiertas del vínculo (`scanner.stopped` motivo `REEMPLAZADA`) y crea una nueva;
   con `sesion_id` reanuda una `PAUSADA` solo si `operacion_cliente_id` coincide (la
   PC confirma así el carrito recuperado). El servidor responde a la PC
   `scanner.started` (`operacion_cliente_id`, `contexto`, `estado`, `vence_en`) y
   reenvía `scanner.start` al móvil con los mismos datos.
7. **Notificaciones:** se encolan en la transacción y se publican tras el commit
   (rollback ⇒ nada). `products.updated` e `inventory.updated` llevan como mucho 200
   `producto_ids` y `completo:false` si se truncó; siempre se acompaña
   `sync.required` con el cursor. Proceso único: el registro de conexiones vive en
   memoria (sin Redis, conforme al alcance).

## Consecuencias
- Los clientes implementan reconexión y refresco por REST/pull ante cualquier pérdida.
- Varios workers requerirían un canal compartido: fuera del MVP; se documenta aquí.
- No cambia ningún endpoint REST ni `openapi.json`.
