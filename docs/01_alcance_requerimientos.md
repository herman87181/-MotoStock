# 01 — Alcance y requerimientos

## Objetivo
Controlar existencias y ventas de repuestos de moto con cámara Android y aplicación desktop. Una tienda, un propietario, un móvil y una PC vinculados. El móvil es el dispositivo principal. No se requiere lector físico. Se contabilizan unidades enteras, no lotes, cajas, litros o metros. Compatibilidad con motos en descripción opcional, categorías creadas por el dueño.

## Requerimientos funcionales

MVP = primera versión comercial; futuro = reservado, no implementar ahora. Se mantiene la numeración histórica.

| ID | Requerimiento | Estado |
|---|---|---|
| RF-01 | Iniciar sesión con usuario y contraseña, mantener sesión segura. | MVP |
| RF-02 | Registrar, editar, activar y desactivar productos. | MVP |
| RF-03 | Escanear con cámara Android, incluyendo offline. | MVP |
| RF-04 | Integrar lector físico USB/Bluetooth. | Futuro |
| RF-05 | Identificar por códigos de fábrica y alternativos. | MVP |
| RF-06 | Generar códigos internos offline si no hay código de fábrica. | MVP |
| RF-07 | Generar etiquetas PDF individuales o múltiples. | MVP |
| RF-08 | Registrar entradas de varios productos con proveedor texto opcional. | MVP |
| RF-09 | Registrar salidas no comerciales justificadas. | MVP |
| RF-10 | Consultar stock y disponibilidad. | MVP |
| RF-11 | Buscar por nombre, marca, código interno, código de barras. | MVP |
| RF-12 | Crear, editar y administrar categorías propias. | MVP |
| RF-13 | Sincronizar catálogo e inventario entre dispositivos. | MVP |
| RF-14 | Consultar historial de movimientos/Kardex. | MVP |
| RF-15 | Adjuntar fotos. | Fuera del MVP |
| RF-16 | Registrar precio de venta; no costo de adquisición. | MVP |
| RF-17 | Alertar stock mínimo y agotado en panel y notificaciones móviles. | MVP |
| RF-18 | Exportar inventario a Excel. | MVP |
| RF-19 | Gestión de usuarios, roles y permisos múltiples. | Futuro |
| RF-20 | Conteos generales/parciales y ajustes justificados. | MVP |
| RF-21 | Módulo completo de proveedores. | Futuro |
| RF-22 | Reportes estadísticos avanzados. | Futuro |
| RF-23 | Vincular PC y teléfono mediante QR temporal. | MVP |
| RF-24 | Solicitar modo lector desde PC; si app en fondo, notificación y acción del usuario. | MVP |
| RF-25 | Transmitir códigos y recibir confirmación en tiempo real. | MVP |
| RF-26 | Cambiar modo lector/POS independiente. | MVP |
| RF-27 | Confirmar venta con múltiples productos. | MVP |
| RF-28 | Calcular subtotal, descuento y total. | MVP |
| RF-29 | Registrar efectivo, Yape o Plin manualmente. | MVP |
| RF-30 | Confirmar ventas móviles offline con permiso vigente. | MVP |
| RF-31 | Sincronizar automáticamente operaciones pendientes. | MVP |
| RF-32 | Visualizar conexión, modo y estado de dispositivos. | MVP |
| RF-33 | Consultar historial y detalle de ventas. | MVP |
| RF-34 | Anular ventas online con historial y reversión correspondiente. | MVP |
| RF-35 | Registrar devoluciones totales/parciales online. | MVP |
| RF-36 | Aplicar descuento fijo en soles sobre total de venta. | MVP |
| RF-37 | Admitir pagos mixtos. | MVP |
| RF-38 | Calcular vuelto de efectivo. | MVP |
| RF-39 | Generar comprobante interno PDF. | MVP |
| RF-40 | Compartir e imprimir comprobantes. | MVP |
| RF-41 | Consultar resumen diario por método de pago, reembolsos e ingresos netos por ventas. | MVP |
| RF-42 | Transferir control operativo exclusivo de forma segura. | MVP |
| RF-43 | Crear/editar productos, categorías, entradas y conteos offline; ajustes derivados de conteo. | MVP |
| RF-44 | Sincronización manual. | MVP |
| RF-45 | Consultar y resolver conflictos conservando operación original. | MVP |
| RF-46 | Consultar últimos 30 días de ventas en móvil offline. | MVP |
| RF-47 | PIN local opcional. | MVP |
| RF-48 | Consultar actividad de auditoría. | MVP |
| RF-49 | Gestionar y revocar dispositivos vinculados. | MVP |
| RF-50 | Configurar nombre comercial del negocio. | MVP |
| RF-51 | Recuperar datos sincronizados en teléfono nuevo. | MVP |
| RF-52 | Copias y restauración mediante administración técnica. | MVP |
| RF-53 | Restablecer contraseña mediante administrador técnico. | MVP |

**Total:** 53 RF, 48 MVP, 5 fuera del MVP/futuro.

## Requerimientos no funcionales

| ID | Requerimiento y criterio |
|---|---|
| RNF-01 | Identificación de código a producto <2 s en condiciones normales, objetivo medible. |
| RNF-02 | UI simple, en español, mobile-first, accesible. |
| RNF-03 | HTTPS y WSS en producción. |
| RNF-04 | Códigos únicos, stock no negativo y referencias válidas. |
| RNF-05 | Android, Windows; Linux también soportado para escritorio/desarrollo. |
| RNF-06 | Miles de productos sin rediseño; carga de prueba inicial propuesta: 10 000 SKUs. |
| RNF-07 | Monolito modular, código tipado y mantenible. |
| RNF-08 | Backup semanal, retención 7 días; conservar última copia válida hasta sustitución verificada. |
| RNF-09 | Consistencia de catálogo, stock y operaciones entre dispositivos. |
| RNF-10 | Idempotencia de escrituras y escaneos reenviados. |
| RNF-11 | Trazabilidad de operaciones importantes. |
| RNF-12 | Portabilidad de PostgreSQL mediante dump/restore y migraciones. |
| RNF-13 | Operaciones móviles offline autorizadas con datos locales. |
| RNF-14 | Persistencia de pendientes tras cierres y reinicios. |
| RNF-15 | Código enviado/confirmado <1 s en condiciones normales, objetivo medible con red definida. |
| RNF-16 | Vinculación autenticada, temporal y revocable. |
| RNF-17 | Evitar repetición accidental de escaneos sin impedir escaneo intencional. |
| RNF-18 | Reconexión sin volver a vincular. |
| RNF-19 | Credenciales protegidas; no incluir secretos de servidor en clientes. |
| RNF-20 | Exactitud monetaria, céntimos enteros en API/SQLite. |
| RNF-21 | Atomicidad de ventas y movimientos. |
| RNF-22 | Pull incremental, sin descarga completa en cada inicio. |
| RNF-23 | Errores técnicos observables sin información sensible. |
| RNF-24 | Restauración documentada y probada. |
| RNF-25 | Historial comercial y auditoría no destructivos. |
| RNF-26 | Decodificación de cámara local; no transmitir video. |

## Fuera de alcance
Contabilidad, costo de compra, ganancias, impuestos/facturación electrónica, gestión de clientes, venta fiada/crédito, fotografía, ubicación física, unidades fraccionarias, tablas de compatibilidad de motos, lector físico, múltiples tiendas/usuarios, caja, pasarelas o verificación bancaria automática, reportes avanzados, proveedor como entidad, sincronización LAN, desktop comercial offline, transferencia automática de carrito. No enviar información sensible de pagos a terceros. El PDF es una constancia interna, no sustituye obligaciones tributarias.

## Matriz de capacidades

| Operación | Desktop online autorizado | Android online autorizado | Android offline autorizado |
|---|---|---|---|
| Consultar catálogo | Sí | Sí | Sí (último estado local) |
| Crear/editar producto/categoría y código | Sí | Sí | Sí |
| Venta, descuento, pago, comprobante | Sí | Sí | Sí |
| Entrada y conteo/ajuste derivado | Sí | Sí | Sí |
| Salida no comercial, ajuste directo, reversión | Sí | Sí | No (criterio conservador de diseño) |
| Anular/devolver | Sí | Sí | No |
| Vincular/transferir control | Sí | Sí | No |
| Lector remoto | Solicita | Envía | No |
| Historial | Completo paginado | Completo online | Últimos 30 días + pendientes |
| Etiquetas PDF | Sí | Sí | Sí |
| Resumen diario | Sí | Sí | Parcial/local, identificado como no sincronizado |
| Auditoría | Sí | Sí | Actividad local disponible, sin prometer histórico completo |

El dispositivo sin autoridad puede consultar (si dispone de datos), no confirmar mutaciones comerciales. PIN local y sesión persistente no otorgan por sí solos autorización de escritura.
