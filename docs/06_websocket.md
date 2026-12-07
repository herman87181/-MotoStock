# 06 — WebSocket, vínculo y escáner remoto

## Transporte y autorización
`wss://<servidor>/api/v1/ws`; autenticación Bearer en handshake desde cliente nativo, nunca tokens en URL ni logs. Revalidar sesión/expiración/revocación y desconectar/renovar; una conexión lógica por dispositivo, reemplazar anterior de forma controlada. Mensajes JSON limitados (propuesta 16 KiB), schema estricto, rate limit, heartbeat, timeout y backoff con jitter. Solo enviar a dispositivos del mismo propietario/vínculo activo, comprobar tipo, sesión de escaneo y contexto. Presence informativa, no autorización de control. Nada de video ni fotos. Publicar notificaciones comerciales después de commit; si se pierde evento, recuperar REST. Proceso único FastAPI inicialmente, sin asumir memoria compartida entre workers.

Sobre: `{version:1, evento, id_evento:UUID, sesion_id?:UUID, datos:{...}}`; para mensajes de escáner usar sesión obligatoria. Identidad deriva de conexión. Eventos notificación servidor llevan cursor/IDs, no autoridad de escritura por sí solos.

| Evento | Emisor → receptor (vía servidor) | Datos / condición |
|---|---|---|
| device.connected | S→clientes | dispositivo_id,tipo,estado |
| device.disconnected | S→clientes | dispositivo_id,estado |
| scanner.start | PC→S→móvil | operacion_cliente_id,contexto VENTA/ENTRADA/CONTEO/CONSULTA/REGISTRO; server crea sesión y responde id/vence_en; solo PC autorizada para escritura si contexto muta |
| scanner.ready | móvil→S→PC | sesión, permisos cámara y modo lector activo |
| scanner.busy | móvil→S→PC | motivo (carrito activo/PIN/permisos), no forzar cambio |
| scanner.barcode | móvil→S→PC | codigo,formato, id_evento estable por escaneo intencional |
| scanner.ack | PC→S→móvil | id_evento_escaneo,resultado ACEPTADO/DESCONOCIDO/INACTIVO/STOCK_INSUFICIENTE/ERROR, producto_id?,mensaje? |
| scanner.stop | PC/móvil→S | sesión, motivo |
| scanner.stopped | S→clientes | sesión, motivo |
| control.transfer_requested | S→clientes | transferencia_id,destino_id,version_control |
| control.changed | S→clientes | estado,dispositivo_autorizado_id,version_control,cursor (refrescar REST) |
| inventory.updated | S→clientes | producto_ids acotados,cursor |
| products.updated | S→clientes | producto_ids,cursor |
| sales.created | S→clientes | venta_id,cursor |
| sync.required | S→móvil | cursor |
| session.revoked | S→cliente | motivo genérico, invalidar conexión |
| error | S→cliente | codigo,mensaje,id_evento_referencia? |

## Máquina de estados
SOLICITADA → ACTIVA si móvil confirma, o CERRADA por rechazo/vencimiento. ACTIVA → PAUSADA al desconectar; PAUSADA → ACTIVA solo si misma sesión/contexto vigente, PC confirma carrito recuperado y vínculo sigue activo. Cualquier estado → CERRADA al cancelar, revocar, completar operación o vencimiento. No usar sesión vieja con nuevo carrito. Si conexión perdida en ambos y el contexto no se conserva, cerrar y abrir sesión nueva. No reenviar escaneos viejos a nueva venta.

## Flujo nominal
1. PC inicia con UUID de contexto (carrito local único), solicita escáner. Backend verifica vinculación, autoridad si procede, crea sesión y la persiste. Móvil POS sin carrito y desbloqueado acepta; si no, rechaza o solicita intervención. En background enviar notificación FCM propuesta, usuario abre app y verifica sesión vigente. Si bloqueado/PIN, desbloqueo explícito. Cámara solo foreground y permiso otorgado.
2. CameraX + ML Kit modelo integrado decodifica local; para cada lectura intencional generar UUID; debouncing por desaparición/reentrada del código o disparo explícito, no timer que multiplica unidades manteniendo cámara fija. Permitir ajuste manual cantidad.
3. En modo remoto guardar temporalmente evento pendiente con ID, enviar a servidor; éste persiste evento/identidad/hash de contenido y reenvía a PC, sin tocar inventario. PC valida sesión/contexto y deduplica por ID antes de agregar al carrito; si repite el mismo ID retorna resultado previo. Si PC pierde estado local del contexto, no reconstruir por reenvíos a ciegas, cerrar sesión y avisar. Si requiere recuperación tras reinicio, conservar IDs procesados junto con único carrito local.
4. PC responde ACK con id_evento_escaneo y resultado; servidor comprueba origen y guarda terminal, retorna al móvil. ACK exitoso = señal visual, vibración y sonido (respetar configuración/permiso SO); desconocido permite alta/vincular en el dispositivo autorizado, no crea producto solo. Sin ACK no se indica éxito, suspender o reintentar mismo evento. Si recibe ACK perdido se recupera del registro, no agrega otra unidad.
5. PC confirma venta por REST con ID de operación comercial diferente del ID escaneo; detiene sesión antes de confirmar para evitar mutación de carrito en tránsito. Cerrar sesión invalida eventos pendientes, no revierte venta.

## Disponibilidad y pruebas
PC sin internet: suspendido, no confirmar. Móvil sin internet: modo remoto imposible; solo POS offline con permiso propio. Reintento conexión no vuelve a vincular, no abre cámara automáticamente en pantalla bloqueada. QR token aleatorio mínimo 128 bits, propuesta 5 minutos, un uso transaccional, asociado a PC/usuario; no usar código de producto como token. FCM es integración propuesta para segundo plano, configurar y verificar antes de prometer disponibilidad; app force-stopped, notificación deshabilitada, dispositivo sin servicios compatibles o red caída pueden impedir entrega. Mostrar opción manual y estado no disponible. Pruebas: token expirado/reutilizado, sesión no autorizada, ID duplicado/diferente contenido, ACK perdido, reconnect, carrito nuevo, app fondo/bloqueada, permisos cámara, teléfono/PC desconectados. No medir latencia usando simulación.
