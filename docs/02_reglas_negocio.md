# 02 — Reglas de negocio aprobadas

90 reglas activas; RN-25 retirada. No reutilizar identificadores. Las precisiones técnicas en otros documentos desarrollan estas reglas sin ampliar el alcance.

## Productos (6)
| ID | Regla |
|---|---|
| RN-01 | Cada producto tiene ID y código interno únicos e inmutables. |
| RN-02 | Variantes de marca, medida o presentación comercial se registran por separado. |
| RN-03 | Compatibilidad con motos solo como descripción opcional; no duplicar existencias por modelo. |
| RN-04 | Venta y stock por unidades enteras; nombre, categoría, precio y stock inicial; marca, parte, descripción, stock mínimo opcionales. Sin costo de compra, fotos ni ubicación. |
| RN-05 | Categorías creadas por el propietario; ninguna predefinida. |
| RN-06 | Productos con historial no se eliminan; se desactivan conservando referencias. |

## Códigos de barras (9)
| ID | Regla |
|---|---|
| RN-07 | Admite códigos de fábrica e internos, conservados como texto. |
| RN-08 | Unidades idénticas del mismo producto comparten código. |
| RN-09 | Código único global, no se reutiliza al desactivar. |
| RN-10 | Se permiten varios códigos para la misma unidad comercial de un producto. |
| RN-11 | Código desconocido permite registrar o asociar explícitamente; no alta automática. |
| RN-12 | Generar barra interna solo si no hay código de fábrica; generación offline sin colisiones. |
| RN-13 | Etiqueta PDF para impresora convencional con nombre, código, precio y marca si existe. |
| RN-14 | Repetición intencional o cambio de cantidad; prevenir escaneos accidentales. |
| RN-15 | Escaneo solo identifica o agrega según contexto; no altera existencias directamente. |

## Inventario (9)
| ID | Regla |
|---|---|
| RN-16 | Toda modificación de existencias genera movimiento: entrada, venta, pérdida/daño, devolución cliente apta, devolución proveedor o ajuste. |
| RN-17 | Stock inicial positivo crea movimiento de entrada; cero no genera movimiento de cantidad cero. |
| RN-18 | Bloquear salida o venta que supere stock; solicitar conteo/ajuste justificado, no fabricar existencias. |
| RN-19 | Entrada de varios productos en una operación; proveedor texto opcional y confirmación antes de cambiar stock. |
| RN-20 | Kardex con fechas, cantidades, tipo, stock anterior y resultante, motivo y referencia cuando aplique. |
| RN-21 | Conteos generales o parciales, distinguiendo no contado de cero; solo aplicar diferencias tras confirmar. |
| RN-22 | No editar stock directamente; ajustes con motivo obligatorio. |
| RN-23 | Alertas de stock bajo y agotado en panel y notificación móvil. |
| RN-24 | Movimientos confirmados inmutables; corrección mediante reversión trazable. |
| RN-25 | RETIRADA: valoración de inventario y cálculo de ganancias. |

## Ventas (12)
| ID | Regla |
|---|---|
| RN-26 | Ventas anónimas con ID único y múltiples productos. |
| RN-27 | Agregar por escaneo o búsqueda/selección; repetir SKU acumula cantidad. |
| RN-28 | Una venta en curso; carrito temporal sin afectar inventario. No múltiples borradores. |
| RN-29 | Validar existencias antes de confirmar; si falla una línea, no confirmar ninguna. |
| RN-30 | Venta, detalles, pagos, salidas y stock se confirman como una operación atómica. |
| RN-31 | Precio y nombre históricos; precio vigente editable solo en catálogo. |
| RN-32 | Descuento voluntario solo sobre total de venta. |
| RN-33 | Estados: borrador local, confirmada, anulada, devuelta parcial/total; estado sync separado. |
| RN-34 | Anular con motivo, sin borrar; reponer solo mercancía recuperada y apta. |
| RN-35 | Devoluciones totales/parciales vinculadas a venta; importe y aptitud para regresar a stock. |
| RN-36 | Historial filtrable por fechas, producto, método y estado. |
| RN-37 | Comprobante interno PDF imprimible y compartible (WhatsApp mediante opciones del SO), no tributario. |

## Precios y pagos (11)
| ID | Regla |
|---|---|
| RN-38 | PEN, precisión decimal de dos posiciones. |
| RN-39 | Precio único positivo, editable en formulario; no modificar en carrito. |
| RN-40 | Subtotal suma de precio por cantidad; total subtotal menos descuento. |
| RN-41 | Descuento fijo en soles entre cero y subtotal, sin total negativo. |
| RN-42 | Solo efectivo, Yape y Plin, verificación manual por propietario. |
| RN-43 | Cálculo automático de vuelto de efectivo. |
| RN-44 | Pagos mixtos permitidos; suma aplicada igual al total. |
| RN-45 | No guardar número de operación ni captura de pago digital. |
| RN-46 | Solo ventas totalmente pagadas, no fiado o cuotas. |
| RN-47 | Reembolso manual, registrado con importe, método, fecha y motivo; considerar descuento original. |
| RN-48 | Resumen diario por método, importe vendido menos reembolsos; no ganancias ni caja. Comprobante incluye solo nombre del negocio como dato comercial. |

## Modos de funcionamiento (12)
| ID | Regla |
|---|---|
| RN-49 | POS móvil independiente con funciones esenciales. |
| RN-50 | Modos lector y POS mutuamente excluyentes. |
| RN-51 | Vinculación mediante QR temporal, de un solo uso. |
| RN-52 | PC solicita lector; app en primer plano disponible puede cambiar, en fondo/bloqueo requiere intervención por notificación. |
| RN-53 | Teléfono decodifica localmente y envía código, sesión y evento a través del servidor. |
| RN-54 | En modo lector la PC administra carrito y operación; teléfono no vende por su cuenta. |
| RN-55 | Escaneo exitoso confirmado: sonido, vibración y señal visual. |
| RN-56 | Cambio manual de modo; POS predeterminado; finalizar/cancelar carrito antes de cambiar. |
| RN-57 | Si se desconecta PC, conservar carrito; descartarlo explícitamente antes de nueva venta móvil. Si confirmación incierta, reconciliar antes de repetir. |
| RN-58 | Reconexión sin revincular; deduplicar eventos. |
| RN-59 | Una PC y un teléfono vinculados al inicio; revocables. |
| RN-60 | Comunicación por servidor e internet; PC online, móvil offline solo con autoridad vigente. |

## Sincronización (16)
| ID | Regla |
|---|---|
| RN-61 | PostgreSQL es el registro central oficial de lo sincronizado. |
| RN-62 | Copia local de catálogo, stock, configuración, últimos 30 días de ventas y todos los pendientes. |
| RN-63 | Offline móvil autorizado: ventas, productos, categorías, entradas, conteos y ajustes derivados; anulaciones/devoluciones online. |
| RN-64 | Cola persistente, incluso al cerrar/reiniciar app. |
| RN-65 | Sincronización automática y manual. |
| RN-66 | Identificadores únicos generables offline. |
| RN-67 | Idempotencia: no duplicar efectos. |
| RN-68 | Respetar orden y dependencias. |
| RN-69 | Estado sync independiente del comercial. |
| RN-70 | Autoridad exclusiva para mutaciones comerciales. Transferencia segura; si ambos offline y PC tiene control, móvil espera. |
| RN-71 | Conflicto: conservar operación, notificar y revisión manual. |
| RN-72 | Descarga incremental tras bootstrap consistente. |
| RN-73 | Actualizaciones online mediante eventos y reconciliación REST. |
| RN-74 | Desactivaciones sincronizadas; conservar históricos. |
| RN-75 | Conservar fallos e incertidumbre para recuperar, no duplicar; cierre de sesión bloqueado con pendientes. |
| RN-76 | Mostrar conexión, última sincronización y pendientes/conflictos. |

## Seguridad y auditoría (15)
| ID | Regla |
|---|---|
| RN-77 | Una cuenta propietario; sin registro público. |
| RN-78 | Usuario/contraseña y primer login online. |
| RN-79 | Sesión persistente segura; revocable. |
| RN-80 | PIN local opcional, sin biometría. |
| RN-81 | Acciones sensibles requieren confirmación explícita, no reingresar contraseña. |
| RN-82 | HTTPS/WSS, autenticación y acceso restringido a BD. |
| RN-83 | Validación del servidor para toda mutación. |
| RN-84 | Auditar operaciones relevantes, no consultas ni pulsaciones. |
| RN-85 | Auditoría con actor, dispositivo, fechas local/servidor, acción y datos antes/después pertinentes. |
| RN-86 | Auditoría no editable/eliminable desde apps. |
| RN-87 | Backup semanal, retención siete días; restauración probada. |
| RN-88 | Recuperar información sincronizada en nuevo teléfono; no prometer recuperar datos nunca enviados. |
| RN-89 | Restablecimiento por administrador técnico, previa verificación del propietario; revocar sesiones. |
| RN-90 | Almacenamiento privado y tokens protegidos; no secretos de servidor en clientes. |
| RN-91 | Logs técnicos relevantes sin contraseñas, PIN ni tokens. |
