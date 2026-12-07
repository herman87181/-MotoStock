# 09 — Interfaces, documentos y experiencia de uso

## Sistema de diseño
Español, PEN, fechas Lima; moderno, minimalista, profesional. Flutter widgets con ThemeData/tokens propios, estética inspirada en shadcn/ui, sin Tailwind/React. Android Material 3. Paleta inicial verde oscuro para acciones, neutros claros/oscuros, contraste accesible; colores no son el único indicador. Navegación clara, teclado y foco desktop, acciones primarias cómodas móvil, tipografía legible, estados vacíos/carga/error, sin animaciones que retrasen cobro. Diseño visual es propuesta, no capturas de app implementada. No gráficos de ganancias ni métricas inventadas.

## Pantallas
| Pantalla | Móvil | Desktop | Criterio |
|---|---|---|---|
| Login y PIN | Sí | Sí | usuario/contraseña, sesión persistente, PIN opcional, bloqueo seguro |
| Inicio | Sí | Sí | ventas del día, stock bajo/agotado, acceso rápido, estado sync/control |
| Catálogo | Sí | Sí | buscar nombre/marca/códigos, categoría, activos/inactivos, precio, stock |
| Alta/edición | Sí | Sí | nombre, categoría, precio, stock inicial solo alta; marca/parte/desc/mínimo opcional; escanear/asociar código; sin fotos/costos |
| Categorías | Sí | Sí | dueño crea, sin seeds; impedir desactivar con productos activos |
| Inventario/Kardex | Sí | Sí | cantidades, historial y filtros, entradas/salidas/ajustes según capacidad |
| Conteo | Sí | Sí | general/parcial, progreso, cero vs no contado, discrepancias y confirmación |
| POS | Sí | Sí | carrito único, escaneo o búsqueda, cantidades, stock, descuento fijo |
| Cobro | Sí | Sí | efectivo/Yape/Plin, mixto, efectivo recibido, vuelto, total, verificar manualmente |
| Venta confirmada | Sí | Sí | estado comercial y sync separados, PDF, compartir/imprimir |
| Historial | Sí | Sí | filtros, detalle, devoluciones/anulación online, motivo y reembolso |
| Lector remoto | Sí | Solicita | sesión vinculada, resultado por ACK, sonido/vibración/visual, stop |
| Dispositivos/control | Sí | Sí | vínculo QR, autoridad, cambio de dispositivo, bloqueos comprensibles |
| Sync/conflictos | Sí | Consulta/gestión online autorizada | pendientes, error, última sincronización, reintento, revisión manual |
| Actividad | Sí | Sí | auditoría paginada, antes/después, no edición |
| Configuración | Sí | Sí | nombre negocio, PIN, sesión; sin roles/caja |
| Reportes/documentos | Sí | Sí | resumen diario, Excel online, etiquetas y comprobante PDF |

Android navegación inferior propuesta Inicio/Productos/Escanear/Ventas/Más; escaneo contextual en POS, ingreso, conteo, registro y consulta. Desktop sidebar con Inicio, POS, Catálogo, Inventario, Ventas, Dispositivos, Actividad, Ajustes. POS desktop tabla central y panel total/pago, acceso por teclado, botón activar lector; no requerir teléfono para venta manual cuando tiene autoridad. Móvil modo POS predeterminado, banner modo lector cuando activo.

## Flujos clave
- Alta con código: escanear → buscar local/remoto según modo → si existe abrir ficha, si no elegir nuevo/asociar → confirmar. Alta sin código: crear y generar Code128 al guardar. Stock inicial movimiento, no edición posterior desde ficha. No alta automática por escaneo.
- Entrada: agregar múltiples SKUs, editar cantidades, proveedor texto opcional, confirmar. Salida/ajuste directo online, motivo requerido. Conteo físico offline permitido, ajuste derivado al confirmar.
- Venta: agregar productos, agrupar SKU, bloquear stock insuficiente, precio solo catálogo, aplicar descuento fijo, elegir pagos, verificar pago completo, confirmar una vez; deshabilitar doble clic, persistir ID antes de envío. No actualizar stock antes de confirmar. Si respuesta incierta, pantalla de verificación, no botón que cree nueva venta equivalente. Móvil autorizado guarda local + cola; UI diferencia pendiente de sincronización de fallida. Si PC pierde red, conservar carrito y ofrecer descartar explícitamente; no transferir automáticamente.
- Devolución: seleccionar venta y unidades aún devolvibles, indicar si aptas para stock, motivo, importe calculado con descuento original, método(s), confirmar reembolso manual; no exceder vendido/pagado. No pasar dinero automáticamente.
- Control: mostrar quién tiene permiso y por qué no se puede vender. Solicitar transferencia online, congelación/drenaje, progreso, estado incierto, reanudar; no mostrar éxito hasta persistir nueva autoridad.

## Documentos
**Etiqueta PDF A4:** nombre, marca (si existe), código humano, barra válida (formato de código asociado), precio S/ con dos decimales. Seleccionar cantidades y código por producto, vista previa, márgenes y quiet zones según simbología, no deformar barras, no usar imágenes ficticias. Propuesta plantilla configurable de etiquetas por hoja; probar impresión 100% escala y lectura real en Android. Si precio cambia, aviso de reimpresión; etiqueta no define precio vigente. PDF convencional, no impresora térmica en MVP. Códigos internos Code128; códigos fábrica generar representación compatible con su formato.

**Comprobante interno PDF:** nombre negocio snapshot, número único de venta, fecha Lima, productos/nombre histórico/cantidad/precio/subtotal, descuento total, importe total, medios de pago e importes, vuelto si efectivo, aviso `Comprobante interno — no es comprobante tributario`. Sin datos cliente, RUC inventado, dirección, logo obligatorio, referencia Yape ni costo. Generar desde snapshots; offline mostrar estado pendiente sync como metadato visible si corresponde; reimpresión no crea venta. Android compartir por selector SO (WhatsApp si instalado), desktop guardar/imprimir mediante diálogo; no prometer envío automático ni proveedor WhatsApp. Verificar compatibilidad de impresión/PDF y fuentes en ambos SO.

**Excel:** columnas código interno, nombre, categoría, marca, número de parte, descripción, precio venta, stock actual/mínimo, estado, códigos asociados si útil; cabeceras y filtro, datos reales, sanitizar valores de texto para evitar fórmulas inyectadas. No costos/fotos/ganancias. Exportación online.

**Alertas:** panel lista agotados (stock=0) y bajo mínimo (umbral configurado, stock>0 y <= mínimo); activos. Notificación móvil al cruzar umbral o pasar a agotado, agrupar y no repetir en cada recomposición; local tras operación offline o pull. Permiso del SO y restricciones de fondo, panel siempre disponible. Push para eventos servidor puede evaluarse con FCM, no depender de entrega para consistencia.
