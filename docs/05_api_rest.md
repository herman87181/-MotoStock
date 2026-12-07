# 05 — API REST v1

## Convenciones comunes
Base `/api/v1`, JSON UTF-8, HTTPS producción, atributos en español, UUID, fecha ISO 8601 UTC, dinero entero en céntimos (0..999999999999), cantidades enteras positivas donde corresponda. No aceptar floats, booleanos como números ni campos comerciales desconocidos. Validar límites de strings, listas, payloads y paginación. Autenticación `Authorization: Bearer <access token>`; identidad usuario/dispositivo desde sesión verificada, nunca confiar en cuerpo. Rutas estáticas antes de dinámicas. No redirecciones HTTP inseguras.

Lectura simple 200 con objeto; lista 200 `{items: [...], siguiente_cursor: null|string}`. Cursor de listado opaco, orden estable (campo de orden + UUID); `limite` default 50, máximo 200; cursor de sincronización numérico separado. Creación 201; acciones 200 con estado/resultados; logout 204. PDF `application/pdf`, Excel MIME XLSX con nombres de archivo seguros. Errores uniformes `{"error":{"codigo":"...","mensaje":"...","detalles":{},"request_id":"..."}}` (sin secretos). Códigos 400 sintaxis, 401 sesión, 403 autorización, 404 no existe, 409 conflicto/stock/control/versión, 422 validación, 429 límite, 503 indisponible, 500 inesperado. Incluir `Retry-After` cuando aplique. No devolver stack trace. Health sin información sensible.

**Mutaciones comerciales** (catálogo, códigos, inventario, ventas, devoluciones, configuración comercial): `Idempotency-Key: UUID`, `X-Control-Version: bigint`; autenticación, recibo, fencing, transacción. `version_esperada` en edición de registro; `version_stock` para conteo. El ID del recurso no sustituye la clave de operación. Una operación online o offline debe recorrer el mismo servicio y registro idempotente. Al repetir un éxito devolver su respuesta comercial original; identidad y hash deben coincidir. Hash normalizado de tipo + payload + versión + fecha de negocio (con semántica estable entre REST y push). No confundir error HTTP con venta rechazada si la respuesta se perdió.

## Catálogo de endpoints y contratos

Notación: `P` escritura comercial con cabeceras anteriores; `A` autenticado; `U` público limitado; `T` transferencia especializada idempotente. `?` opcional; `id` UUID de recurso; los objetos de respuesta no incluyen columnas técnicas/secretos. Campos definidos en `04_modelo_datos.md` son la base de DTOs; mapear montos a `*_centimos`. Listas paginadas salvo datos acotados de estado. Cada endpoint debe tener schema Pydantic, response_model, errores documentados y prueba; exportar OpenAPI generado desde FastAPI, no solo esta tabla.

### Auth y catálogo
| Método y ruta | Acceso | Entrada | Respuesta / semántica |
|---|---|---|---|
| POST /auth/login | U | nombre_usuario, password, dispositivo {id,tipo,nombre} | access_token, refresh_token, expiracion, usuario, dispositivo; registra/valida una instalación de cada tipo; no otorga autoridad offline por login |
| POST /auth/refresh | U | refresh_token | nuevo par rotativo; revoca anterior, manejar concurrencia de renovación |
| POST /auth/logout | A | sesión actual | 204; móvil bloquea si pendientes o permiso offline no liberado; servidor comprueba condición conocida |
| GET /auth/me | A | — | usuario, dispositivo, sesión vigente |
| POST /auth/change-password | A | password_actual, password_nuevo | revoca sesiones; no perder pendientes, exigir sincronizar antes del cambio normal |
| GET /productos | A | buscar?, categoria_id?, activo?, limite?, cursor? | lista Producto |
| POST /productos | P | ProductoAlta | Producto + códigos + operación stock inicial si >0 |
| GET /productos/{id} | A | — | Producto |
| PATCH /productos/{id} | P | version_esperada, campos editables | Producto; stock/ID/código interno prohibidos |
| POST /productos/{id}/desactivar | P | version_esperada | Producto inactivo |
| POST /productos/{id}/activar | P | version_esperada | Producto activo si categoría activa |
| GET /categorias | A | buscar?, activo?, limite?, cursor? | lista Categoría |
| POST /categorias | P | id,nombre,descripcion? | Categoría |
| PATCH /categorias/{id} | P | version_esperada,nombre?,descripcion? | Categoría |
| POST /categorias/{id}/desactivar | P | version_esperada | Categoría, rechazar si productos activos |
| GET /codigos/buscar | A | codigo query string, formato? | Producto + Código; 404 desconocido; inactivo visible, no vendible |
| GET /productos/{id}/codigos | A | activo? | lista Código |
| POST /productos/{id}/codigos | P | id,codigo,formato,version_esperada | Código FABRICA, validar propiedad y unicidad |
| POST /productos/{id}/codigos/generar | P | id,version_esperada | Código INTERNO solo si no fábrica; reutiliza interno histórico del mismo producto si corresponde |
| POST /codigos/{id}/desactivar | P | version_esperada | Código inactivo; mantener reserva histórica; evitar dejar activo sin forma de identificación según RN-12 |

Producto: id, categoria_id, codigo_interno, nombre, marca?, numero_parte?, descripcion?, precio_venta_centimos, stock_actual, stock_minimo?, activo, version, version_stock, creado_en, actualizado_en. ProductoAlta: id, categoria_id, nombre, marca?, numero_parte?, descripcion?, precio_venta_centimos>0, stock_inicial>=0, stock_minimo?, codigo_interno? (obligatorio offline), codigos_fabrica[] (id,codigo,formato), codigo_interno_barra? (id,codigo,formato CODE_128 cuando offline sin fábrica). Backend valida prefijo reservado del cliente. En alta online servidor asigna código usando contador serializado; si cliente lo asigna, verificar. Categoría: id,nombre,descripcion?,activo,version,fechas. Código: id,producto_id,codigo,tipo,formato,activo,version.

### Inventario
| Método y ruta | Acceso | Entrada | Respuesta / semántica |
|---|---|---|---|
| GET /inventario | A | filtros de producto, stock_bajo?, agotado?, limite?, cursor? | lista productos/stock |
| GET /inventario/alertas | A | limite?, cursor? | lista bajo umbral o agotado |
| POST /inventario/entradas | P | id, proveedor?, motivo?, productos[{producto_id,cantidad}], fecha? | Operación con movimientos y stock actualizado |
| POST /inventario/salidas | P | id,tipo PERDIDA_DANO/DEVOLUCION_PROVEEDOR,motivo,productos[{producto_id,cantidad positiva}] | Operación con delta negativo |
| POST /inventario/ajustes | P | id,motivo,productos[{producto_id,delta entero no cero,version_stock}] | Operación justificada online |
| GET /inventario/operaciones | A | tipo?, desde?, hasta?, producto_id?, cursor?, limite? | lista cabeceras |
| GET /inventario/operaciones/{id} | A | — | Operación y movimientos |
| POST /inventario/operaciones/{id}/revertir | P | id_reversa,motivo | Operación inversa no comercial, una sola vez |
| GET /productos/{id}/kardex | A | cursor?, limite?, desde?, hasta? | movimientos por orden estable y referencia |
| POST /inventario/conteos | P | id,tipo,producto_ids[] (parcial),fecha? | Conteo con base/version_stock por producto |
| GET /inventario/conteos | A | estado?,cursor?,limite? | lista conteos |
| GET /inventario/conteos/{id} | A | — | Conteo y detalles |
| PATCH /inventario/conteos/{id}/detalles | P | version_esperada,detalles[{producto_id,cantidad_contada nullable,observacion?}] | Conteo actualizado, sin stock modificado |
| POST /inventario/conteos/{id}/confirmar | P | version_esperada,motivo,aceptar_no_contados bool | Conteo cerrado, operación de ajuste opcional |
| POST /inventario/conteos/{id}/cancelar | P | version_esperada | Conteo cancelado sin ajuste |

Operación: id,tipo,usuario_id,dispositivo_id,proveedor?,motivo?,operacion_original_id?,fecha,registrado_en,movimientos[]; movimiento id,producto_id,cantidad,stock_anterior,stock_resultante,creado_en. Conteo: id,tipo,estado,iniciado_en,finalizado_en?,version,detalles[{producto_id,stock_esperado,cantidad_contada,version_stock,observacion?}],operacion_ajuste_id?. Conteo offline genera las operaciones en el orden local con snapshots explícitos; confirmar compara versiones y conserva pendientes. No convertir no contado a cero.

### Ventas, pagos, devoluciones
| Método y ruta | Acceso | Entrada | Respuesta / semántica |
|---|---|---|---|
| POST /ventas | P | VentaAlta (ver abajo) | Venta confirmada + detalles, pagos, stock actualizado |
| GET /ventas | A | desde?,hasta?,producto_id?,metodo?,estado?,limite?,cursor? | lista Venta resumen |
| GET /ventas/{id} | A | — | Venta completa, devoluciones/resumen |
| POST /ventas/{id}/anular | P | id_anulacion,motivo,detalles reposición,reembolsos[] | Venta anulada + devolución tipo ANULACION; online; no doble devolución |
| POST /ventas/{id}/devoluciones | P | DevolucionAlta | Devolución + estado de venta actualizado |
| GET /ventas/{id}/devoluciones | A | — | lista devoluciones |
| GET /devoluciones/{id} | A | — | devolución, detalles y reembolsos |

VentaAlta: id, codigo_venta? (obligatorio offline), fecha? (obligatoria offline), productos[{producto_id,cantidad>0,precio_unitario_centimos>0,version_producto}], descuento_centimos>=0, confirmar_total_cero? (bool), pagos[{metodo,importe_centimos>0,recibido_centimos?}]. No confiar en subtotal/total del cliente; recomputar. Consolidar líneas SKU y pagos método, rechazar duplicados. Si precio/version no coincide online, error 409 `PRECIO_CAMBIADO`, mostrar nuevo precio y exigir reconfirmación (nuevo ID de operación si contenido cambia). En replay offline aplicar orden y snapshots/versión de catálogo; no recalcular según precio futuro. Pago efectivo recibido>=aplicado, vuelto derivado; digital sin recibido/vuelto; suma aplicada=total. Venta respuesta: id,codigo_venta,fecha,registrado_en,estado,nombre_negocio,subtotal_centimos,descuento_centimos,total_centimos,detalles[{id,producto_id,nombre_producto,codigo_producto,cantidad,precio_unitario_centimos,subtotal_centimos,descuento_asignado_centimos,total_centimos}],pagos[{id,metodo,importe_centimos,recibido_centimos?,vuelto_centimos?}],operacion_inventario_id,sincronizacion. Idempotencia guarda respuesta original; lectura actual puede tener estado comercial posterior.

DevolucionAlta: id,motivo,detalles[{detalle_venta_id,cantidad,reingresa_stock}],reembolsos[{metodo,importe_centimos}],fecha?; servidor calcula importe por algoritmo de datos, no aceptar reembolso superior; exigir concordancia y nueva confirmación si difiere. Para anulación aplicar a todas las cantidades pendientes (si ya devolución parcial, completar como devolución, no anular nuevamente); propietario indica cantidades recuperadas aptas/no aptas, reembolsos efectivos. Respuesta id,venta_id,tipo,motivo,importe_total_centimos,detalles con importe por línea,reembolsos,operacion_inventario_id?,fecha,estado_venta. No emitir devolución offline. Retornos y reembolso en misma transacción.

### Documentos y reportes
| Método y ruta | Acceso | Entrada | Respuesta |
|---|---|---|---|
| POST /documentos/etiquetas | A | items[{producto_id,codigo_id,cantidad}], formato A4 | PDF, precio vigente al generar, limitar páginas/etiquetas |
| GET /ventas/{id}/comprobante | A | — | PDF histórico, marca interna no tributaria |
| GET /reportes/ventas-diarias | A | fecha YYYY-MM-DD (Lima) | fecha,ventas_confirmadas,unidades_vendidas,importe_bruto_centimos,descuentos_centimos,cobrado_centimos,reembolsado_centimos,neto_centimos,metodos[{metodo,cobrado_centimos,reembolsado_centimos,neto_centimos}] |
| GET /reportes/inventario.xlsx | A | categoria_id?,activo?,buscar? | XLSX de catálogo/stock, no costos |

Resumen diario: cobros por fecha de pago de venta, reembolsos por fecha efectiva de devolución. No restar anulación dos veces ni reescribir días históricos; neto puede ser negativo en día de reembolsos. `importe_bruto` es subtotal antes del descuento, `cobrado` total pagado. Reporte no calcula ganancia. PDF local Android usa los mismos snapshots y plantilla semántica.

### Dispositivos/control
| Método y ruta | Acceso | Entrada | Respuesta |
|---|---|---|---|
| GET /dispositivos | A | — | id,nombre,tipo,activo,ultima_conexion,estado_conexion estimado |
| POST /dispositivos/vinculaciones/token | A desktop | — | token opaco QR, expiracion, id_token (sin credenciales) |
| POST /dispositivos/vinculaciones/confirmar | A mobile | token | vinculación id,movil_id,desktop_id,fecha |
| GET /dispositivos/vinculaciones | A | — | vinculación activa o null |
| POST /dispositivos/vinculaciones/{id}/revocar | A | motivo | estado revocado, cerrar escáner; no cambia autoridad |
| POST /dispositivos/{id}/revocar | A | motivo | dispositivo revocado si seguro; si dueño offline requiere recuperación administrativa |
| GET /control/status | A | — | estado,dispositivo_autorizado_id,version_control,ultimo_cursor,transferencia? |
| POST /control/request | T | transferencia_id,destino_id,version_esperada | estado transferencia; bloquea nuevas operaciones según protocolo |
| POST /control/release | T | transferencia_id,version_control,secuencia_final?,cursor_aplicado?,sin_pendientes | libera fuente tras validación, devuelve estado y cursor requerido |
| POST /control/activate | T | transferencia_id,version_control,cursor_aplicado | nueva autorización tras verificación; repetir mismo ID recupera estado |
| GET /control/transfers/{id} | A | — | estado durable de transferencia actual/resultado recuperable; si se implementa retención solo actual, documentar consulta a control/status para anteriores |

No confiar únicamente en `sin_pendientes` del móvil; verificar secuencia final de recibos y ausencia de conflictos, y cliente congelado de forma durable. Ver `07_sincronizacion.md`. La activación de dispositivo perdido es comando técnico con reconciliación, no endpoint de auto takeover.

### Sync y auditoría
| Método y ruta | Acceso | Entrada | Respuesta |
|---|---|---|---|
| GET /sync/bootstrap | A mobile | — | snapshot consistente, cursor, control, catálogo, últimos 30 días, configuración, conteos abiertos; no secretos |
| POST /sync/push | A mobile | operaciones[] (sobre abajo) | resultados por operación y cursor actual; procesar en orden, detener dependencias |
| GET /sync/pull | A mobile | cursor,limite_grupos? | grupos completos con cambios, siguiente_cursor, hay_mas, ultimo_cursor |
| GET /sync/status | A | — | control, cursor central, conflictos conocidos, última actividad (pendientes locales los informa cliente) |
| GET /sync/operations/{id} | A | — | recibo de operación de ese usuario/dispositivo autorizado, estado/resultado/hash; 404 no registrada no prueba que nunca llegue |
| GET /sync/conflicts | A | estado?,cursor?,limite? | conflictos conservados |
| POST /sync/conflicts/{id}/resolve | T | id_resolucion,motivo,accion,datos | resolución auditable; no sobrescribir original; protocolo especializado bajo control |
| GET /auditoria | A | accion?,entidad?,dispositivo_id?,desde?,hasta?,cursor?,limite? | actividad paginada sin secretos |
| GET /auditoria/{id} | A | — | evento |
| GET /configuracion | A | — | nombre_negocio,moneda,zona_horaria,version |
| PATCH /configuracion | P | nombre_negocio,version_esperada | configuración vigente; no cambiar snapshots anteriores |
| GET /health/live | U | — | estado mínimo del proceso |
| GET /health/ready | U | — | 200 listo / 503 no listo; sin datos privados |

Sobre push: `id` UUID de operación, `tipo`, `secuencia_local` monotónica por época, `version_control`, `fecha_dispositivo`, `contenido` (mismo DTO que REST). Tipos permitidos: CREAR_CATEGORIA, EDITAR_CATEGORIA, DESACTIVAR_CATEGORIA, CREAR_PRODUCTO, EDITAR_PRODUCTO, DESACTIVAR_PRODUCTO, ACTIVAR_PRODUCTO, ASOCIAR_CODIGO, GENERAR_CODIGO, DESACTIVAR_CODIGO, ENTRADA, INICIAR_CONTEO, EDITAR_CONTEO, CONFIRMAR_CONTEO, CANCELAR_CONTEO, REGISTRAR_VENTA. No admitir devoluciones, anulaciones ni otros tipos offline. Resultados: id,estado PROCESADA/CONFLICTO/RECHAZADA/NO_PROCESADA,resultado?,error?,cursor_final?. `NO_PROCESADA` no es un recibo definitivo; esperar dependencia. Batches acotados (propuesta 50 y 1 MiB); cada operación atómica individual; respetar grupos de cambio completos. Pull: grupos[{grupo_id,cursor_final,cambios[{cursor,entidad,entidad_id,tipo_cambio,version,contenido}]}]. Cursor expira solo si se define retención de cambios; en v1 conservar cambios, si se compacta usar bootstrap seguro sin descartar cola.

## Ejemplos y OpenAPI
`contracts/ejemplos.json` contiene ejemplos de alta, venta, push, ACK y error. No son un servidor ni schema OpenAPI exhaustivo. OpenCode debe exportar `contracts/openapi.json` desde aplicación real, revisar que TODAS las rutas aquí acordadas estén cubiertas y congelar contrato por fase. Incluir schemas estrictos de cuerpos y respuestas, cabeceras, errores, enums y paginación. Generar pruebas de contrato para Python/Kotlin/Dart. Las dos rutas de revocación de vínculo y consulta de transferencia son extensiones técnicas propuestas del catálogo anterior; si no se implementa histórico de transferencias completo, conservar estado actual/último resultado y documentar comportamiento.
