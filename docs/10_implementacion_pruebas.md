# 10 — Plan de implementación y aceptación

## Fases de trabajo
No arrancar todas las fases en paralelo. Cada una requiere informe real y revisión. El usuario decide continuar. No fechas inventadas ni promesas de producción.

| Fase | Entrega | Criterio de salida |
|---|---|---|
| 0 | Diagnóstico de entorno Fedora, git, Docker, Python, Flutter, Android SDK/JDK; ADR de versiones; estructura y CI inicial | herramientas verificadas, versiones fijadas, README comandos, sin recursos remotos |
| 1 | PostgreSQL local, SQLAlchemy, Alembic, 25 tablas base, permisos, fixtures | upgrade/downgrade/re-upgrade local, restricciones y roles probados |
| 2 | FastAPI auth, catálogo, códigos, autoridad básica, recibo idempotente | login/refresh/revocación, alta y búsqueda, permisos, errores y contrato |
| 3 | Inventario/ventas/pagos/devoluciones, auditoría y cambios cursor | transacciones completas, pruebas reales de concurrencia/rollback, dinero y reversión |
| 4 | Motor sync y transferencia, bootstrap/push/pull, conflictos | pruebas de estado/fencing/reintentos, fallos de red, cursor consistente; no implementar offline comercial cliente antes |
| 5 | Android Kotlin UI, Room, escaneo local, POS, outbox/WorkManager | pruebas de persistencia/reinicio, modo offline con permiso, contratos y sincronización |
| 6 | Flutter desktop Linux, auth, catálogo, inventario, POS, diario de confirmación | flutter analyze/test/build Linux; UI funcional, no mocks en flujo real; Windows CI cuando disponible |
| 7 | QR, lector remoto WS, ACK, notificaciones propuestas | deduplicación, reconnect, permisos cámara, sesión y contexto; probar físico |
| 8 | PDF/Excel, alertas, resumen diario, auditoría UI | etiquetas escaneables impresas, comprobantes históricos, reportes correctos |
| 9 | Integración y auditoría Claude Code | matriz de aceptación, pruebas de seguridad/restore, build Windows/Android, defectos críticos resueltos |
| 10 | Despliegue autorizado | aprobar costos/planes, migraciones revisadas, backup/restore verificado, smoke tests, capacitación y rollback plan |

Antes de fase 2 resolver DDL preciso del esquema mediante migraciones; antes de fase 4 cerrar schemas de resolución por tipo, protocolo de recuperación de transferencia cancelada y retención de resultados, validando ADR sin cambiar invariantes. Antes de fase 7 confirmar mecanismo push (FCM o alternativa que cumpla RF-24, limitaciones explícitas). Antes de fase 10 probar compilación y distribución en Windows real, no solo build. No declarar producción lista por tener UI.

## Matriz mínima de pruebas de aceptación
Todos están **PENDIENTES**; no se han ejecutado pruebas de aplicación.

| ID | Prueba / resultado esperado | Trazabilidad |
|---|---|---|
| AC-01 | Login con usuario válido, inválido y límites; refresh rotativo, reuse revocado; no registro público | RF-01,53; RN-77–82 |
| AC-02 | Solo una cuenta, una instalación activa de cada tipo; PIN opcional y bloqueo; sesión revocada rechaza HTTP/WS | RF-47,49; RN-59,80,90 |
| AC-03 | Crear categoría propia; desactivar con producto activo rechazado; editar versión antigua falla | RF-02,12; RN-05,06 |
| AC-04 | Producto sin código genera barra interna única, offline; código de fábrica conserva ceros, múltiple código válido, duplicado incluso inactivo rechazado | RF-03,05–07; RN-07–15 |
| AC-05 | Stock inicial 0 no produce movimiento cero; positivo registra movimiento y stock consistente | RF-02,08,14; RN-16,17 |
| AC-06 | Entrada multi-SKU con proveedor opcional; una línea inválida produce rollback total | RF-08; RN-19 |
| AC-07 | Salida mayor stock rechazada; ajuste con motivo, reversa única, no edición directa stock o histórico | RF-09,10,14,20; RN-18,22,24 |
| AC-08 | Conteo general/parcial: no contado no es cero, cambio de versión impide aplicar ajuste obsoleto, confirmar una vez | RF-20; RN-21 |
| AC-09 | Stock mínimo, agotado, notificación al cruce, permiso denegado conserva panel | RF-17; RN-23 |
| AC-10 | Venta multi-producto con pagos mixtos; subtotal/descuento/vuelto en céntimos exactos; stock y Kardex correctos | RF-27–29,36–38; RN-30,38–46 |
| AC-11 | Carrito repetido intencional acumula, cámara fija no duplica, cancelar no altera stock, no vender inactivo | RF-03,26,27; RN-14,15,28 |
| AC-12 | Precio histórico no cambia tras edición; precio desactualizado online solicita reconfirmación; no override en carrito | RF-16,33; RN-31,39 |
| AC-13 | Dos confirmaciones concurrentes no dejan stock negativo; rollback inducido en pagos/auditoría/cursor no deja venta parcial | RNF-04,09,21 |
| AC-14 | Mismo ID/contenido antes/después cambio época devuelve recibo, efecto único; ID diferente contenido rechaza | RNF-10; RN-67 |
| AC-15 | Devoluciones parciales con descuento de céntimos no sobrepasan cantidad/importe; devolución final recupera total exacto; no reponer dañados | RF-34,35; RN-34,35,47 |
| AC-16 | Anulación online auditada, sin doble devolución; no borrar venta; reversa genérica no anula venta | RF-34; RN-24,34 |
| AC-17 | Resumen diario por Lima y método, reembolso de otro día sin doble resta, neto negativo posible; sin ganancias | RF-41; RN-48 |
| AC-18 | Móvil offline autorizado: alta categoría/producto, entrada y venta, conteo; reinicio preserva cola, stock e IDs | RF-30,43,46; RN-62–66 |
| AC-19 | Logout bloqueado con pendientes, PIN permite bloquear sin borrar, refresh expirado conserva cola | RF-01,47; RN-75,79,80 |
| AC-20 | Push ordenado, hueco rechaza, dependencia no ejecuta tras error, conflicto conserva venta y requiere revisión | RF-31,44,45; RN-68,71 |
| AC-21 | ACK perdido, reenvío, pull antes/después de ACK, crash entre aplicación y cursor: no doble efecto ni pérdida | RNF-10,14,22; RN-67,72 |
| AC-22 | Bootstrap consistente con cursor; commits concurrentes ordenados; pull no corta grupo; descarga no sobreescribe pendientes | RF-13; RN-72,73 |
| AC-23 | Móvil→PC: bloquear local, drenar, release, activate; respuesta perdida en cada etapa, reinicio de ambos no habilita dos escritores | RF-42; RN-70 |
| AC-24 | PC→móvil con PC apagada pero móvil online, fencing solicitud tardía; confirmación incierta reconciliada | RF-42; RN-57,70,75 |
| AC-25 | Ambos offline con PC control: móvil bloqueado; móvil offline con permiso: PC no puede quitarlo | RN-60,70 |
| AC-26 | QR un solo uso, expira, token de otra instalación rechazado; desvinculación y reconexión | RF-23,49; RN-51,58,59 |
| AC-27 | Scanner ACK perdido/repetido no duplica carrito; sesión antigua no llega a carrito nuevo; sin ACK no sonido éxito | RF-24,25,32; RN-52–58 |
| AC-28 | App background, bloqueada, permisos cámara/push denegados, force-stop; no cámara silenciosa; apertura manual funciona | RF-24; RN-52 |
| AC-29 | PDF A4 con Code128 válido, prueba impresión/escaneo; comprobante PDF histórico, offline, compartir selector SO e imprimir | RF-07,39,40; RN-13,37 |
| AC-30 | Excel exporta stock real, sanitiza fórmulas, no costo/fotos; historial 30 días local + todos pendientes | RF-18,46; RN-62 |
| AC-31 | Auditoría append-only y accesible, logs sin secretos; permisos runtime sin DDL, anon sin acceso | RF-48; RN-82,84–91 |
| AC-32 | Backup semanal y restore aislado validado, pérdida de teléfono y cambio de contraseña sin prometer recuperar pendientes no enviados | RF-51–53; RN-87–90 |
| AC-33 | Carga 10k SKUs, medir identificación y latencia escaneo con red/dispositivo especificados y percentiles; no afirmar SLA si no cumple | RNF-01,06,15 |
| AC-34 | Linux build/test, Windows build + instalación limpia y smoke test, Android APK dispositivo real, UI estados/error | RNF-02,05 |
| AC-35 | Contratos OpenAPI/WS coherentes con clientes, schemas strict y errores uniformes; no funciones fuera alcance | RNF-07,20,23 |

## Revisión y auditoría por Claude Code
Auditar de forma independiente usando la línea base, no solo resumen de OpenCode. Revisar diff y código completo en módulos afectados, migraciones/roles, tests ejecutados, invariantes y errores de borde. Clasificar P0 pérdida de datos/doble cobro/stock/autorización; P1 bloqueo o fallo funcional importante; P2 mantenibilidad/UX/rendimiento; P3 mejora opcional. Hallazgo debe incluir archivo/línea, reproducción, impacto, regla/RF/RNF, corrección propuesta y prueba de regresión. Priorizar P0/P1 antes de avanzar. No declarar defecto sin evidencia, separar hipótesis y limitaciones. No aplicar cambios producción ni instalar secretos. Entregar informe y plan de cambios; correcciones solo según autorización del usuario o alcance explícito de la fase. Volver a correr pruebas después de cambios.

## Formato de cierre por fase
Fase y commit/diff real; objetivos; cambios por archivo; decisiones/ADR; comandos exactos; pruebas (pasadas/fallidas/omitidas, entorno y por qué); criterios AC afectados; riesgos abiertos; pasos siguientes. Estado de fase `PENDIENTE / EN_CURSO / BLOQUEADA / LISTA_PARA_AUDITORIA / APROBADA`. Solo usuario aprueba. Mantener `docs/estado_implementacion.md`; no reemplazar la línea base sin changelog.
