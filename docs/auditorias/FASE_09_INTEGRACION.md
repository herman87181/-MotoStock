# Auditoría de integración — MotoStock, fase 9

| Campo | Valor |
|---|---|
| Alcance | Matriz de aceptación AC-01 a AC-35 (`docs/10_implementacion_pruebas.md`) sobre backend, escritorio y Android |
| Fecha | 2026-12-07 / 2026-12-08 (UTC) |
| Auditor | Claude Code |
| Entorno | PostgreSQL 17 local de pruebas (`motostock_test`, desechable); uvicorn local; Flutter Linux; Android SDK local sin dispositivo físico |
| Fuera de alcance | Fase 10 (despliegue, Render/Supabase, backups de producción): requiere autorización explícita y recursos remotos |
| Dictamen | **APROBADA CON PENDIENTES**: backend y escritorio cumplen lo verificable en local; Android implementado y probado en JVM y contra backend real, sin prueba en dispositivo. Ver §6 |

Estados: **Cumple** (prueba automática real en este repositorio), **Parcial**
(cubierto en parte; se dice qué falta), **Pendiente** (requiere hardware,
dispositivo, red o infraestructura no disponibles aquí, o código aún no revisado).
Ningún estado se basa en simulaciones presentadas como evidencia.

## 1. Evidencia ejecutada

| Comando | Resultado |
|---|---|
| `uv run pytest` (backend, PostgreSQL real) | 172 pasadas, 0 fallidas |
| `ruff check`, `ruff format --check`, `mypy app tests` | sin hallazgos |
| `flutter analyze` / `flutter test` (escritorio) | sin hallazgos / 45 pasadas, 2 omitidas (e2e sin variables) |
| `make desktop-e2e` (uvicorn + base `_test`) | 2/2 pasadas, repetido 2 veces |
| `scripts/carga_local.sh` (10 000 SKU) | ver §3 |
| `make backend-openapi` | `contracts/openapi.json` sin cambios respecto a la app |
| `./gradlew :app:testDebugUnitTest` (Android) | 114 pruebas, 0 fallos, 1 omitida (e2e sin `MOTOSTOCK_E2E_URL`) |
| `scripts/android_e2e.sh` (Android contra uvicorn + `_test`) | 1/1 pasada, incluida la vinculación QR y el WebSocket real del lector móvil |
| `./gradlew :app:lintDebug` / `assembleDebug` | 0 errores, 5 avisos / APK debug generado |

## 2. Matriz de aceptación

| AC | Estado | Evidencia / lo que falta |
|---|---|---|
| AC-01 | Cumple | `test_login_me_y_autoridad`, `test_refresh_rotacion_y_reutilizacion`, `test_login_bloqueado_tras_fallos_sin_revelar_usuario`, `test_refresh_simultaneo_rota_una_sola_vez`. No hay endpoint de registro: la cuenta se crea por CLI. |
| AC-02 | Cumple (falta dispositivo) | PIN y bloqueo en Android (`PinLocalTest`). Una instalación por tipo: `test_primer_login_simultaneo_de_dos_pc`. Sesión revocada en HTTP y WS: `test_logout_revoca_la_conexion`. Falta probar el PIN y la revocación en un teléfono físico. |
| AC-03 | Cumple | `test_no_desactivar_categoria_con_productos_activos`, `test_edicion_con_version_obsoleta`. |
| AC-04 | Cumple (backend) | `test_codigos_validan_checksum_y_equivalencia_upc_ean` (ceros, varios códigos, duplicado incluso inactivo, UPC-A/EAN-13), vectores compartidos Python/Dart. Generación offline en el móvil: §4. |
| AC-05 | Cumple | `test_ac05_stock_inicial_cero_no_genera_movimiento`. |
| AC-06 | Cumple | `test_ac06_entrada_multi_sku_con_linea_invalida_no_aplica_nada`; UI multi-SKU y e2e `registrarEntradaVarios`. |
| AC-07 | Cumple | `test_entrada_salida_ajuste_y_reversa`; permisos sin UPDATE/DELETE en tablas append-only (`test_rol_runtime_sin_delete_y_append_only_sin_update`). |
| AC-08 | Cumple | `test_conteo_parcial_confirma_ajuste`, `test_conteo_cancelado_no_cambia_stock`, `test_conteo_se_rebasa_al_volver_a_contar_y_ajuste_determinista`; e2e de escritorio con conteo parcial confirmado. |
| AC-09 | Cumple (falta permiso denegado en físico) | `test_alertas_de_stock`; panel en Inicio; notificaciones locales en Android (`AlertasStock`). Falta probar en dispositivo el permiso de notificaciones denegado. |
| AC-10 | Cumple | `test_venta_con_descuento_y_pago_mixto`, `test_pagos_no_cuadran`, vectores de reparto de descuento. |
| AC-11 | Cumple (falta cámara física) | No vender inactivo y acumulación en carrito: servidor y POS de escritorio. Cámara fija sin duplicar: `FiltroEscaneoTest` (antirrebote por desaparición, no por temporizador); falta probarlo con la cámara de un teléfono. |
| AC-12 | Cumple | `test_ac12_precio_historico_y_reconfirmacion` (`PRECIO_CAMBIADO`, precio histórico intacto). |
| AC-13 | Cumple | `test_ventas_simultaneas_no_sobrevenden`, `test_ac13_rollback_inducido_no_deja_venta_parcial` (fallo inducido en el cursor: sin venta, pagos, recibo ni cambio de stock/cursor). |
| AC-14 | Cumple | `test_misma_clave_simultanea_produce_un_solo_efecto`, `test_misma_clave_con_contenido_distinto_se_rechaza`, `test_push_con_generacion_obsoleta_no_consume_secuencia_y_reenvio_devuelve_recibo`. |
| AC-15 | Cumple | `test_devoluciones_parciales_acumuladas_cuadran_con_el_total`, `test_devolucion_separa_aptas_y_danadas_de_una_linea`, `test_devoluciones_simultaneas_de_una_linea_no_reembolsan_de_mas`; fórmula idéntica en Dart (vectores) y e2e de devolución parcial. |
| AC-16 | Cumple | `test_devolucion_parcial_y_anulacion`, `test_anulacion_debe_cubrir_todas_las_unidades_pendientes`, `test_anulacion_tras_devolucion_parcial_exige_completar_el_saldo`; ventas no borrables (`test_rol_runtime_no_puede_borrar_ventas_ni_recibos`). |
| AC-17 | Cumple | `test_reporte_ventas_diarias_y_reembolso_de_otro_dia`, `test_reporte_cuenta_ventas_anuladas`, `test_reporte_dia_sin_ventas`. |
| AC-18 | Cumple (falta dispositivo) | `ReinicioTest` con Room en archivo: tras cerrar y abrir, conserva cola, stock proyectado, venta, contador y época, y reanuda la sincronización con el mismo ID. Falta repetirlo en un teléfono físico. |
| AC-19 | Parcial (falta PIN en físico) | Servidor: `test_logout_movil_con_permiso_offline_bloqueado`, `test_logout_pc_conserva_control_y_movil_con_permiso_no_sale`. Móvil: `refreshExpiradoConservaLaColaYLaVentaLocal` (401 no borra cola ni venta; el reenvío usa el mismo ID) y `PinLocalTest` (hash, espera creciente, bloqueo por inactividad). El PIN usa reloj de pared: un cambio manual del reloj puede acortar la espera; es un riesgo aceptado y se prueba en dispositivo. |
| AC-20 | Cumple (servidor) | `test_secuencia_y_tipo_invalido`, `test_conflicto_abierto_bloquea_secuencias_posteriores`, `test_push_mal_formado_queda_en_conflicto_y_no_da_500`, resolución por tipo (ADR-0002). |
| AC-21 | Cumple (servidor) | `test_push_pull_y_recibo_idempotente`, `test_conflicto_por_venta_reenviada_se_vincula_a_su_recibo`, e2e de venta incierta en escritorio. Crash del cliente entre aplicar y avanzar cursor: §4. |
| AC-22 | Cumple | `test_cursor_de_cambios_es_continuo_bajo_concurrencia`, `test_pull_lleva_el_stock_resultante_de_cada_operacion`, `test_bootstrap_entrega_todas_las_ventas_de_30_dias_con_detalles`. |
| AC-23 | Cumple (servidor) | `test_drenaje_movil_a_pc_con_release_verificado`, `test_no_se_puede_liberar_con_pendientes`, `test_release_movil_con_conflicto_abierto_se_rechaza`, `test_venta_y_transferencia_simultaneas_respetan_el_fencing`. |
| AC-24 | Cumple (servidor) | `test_transferencia_completa_ida_y_vuelta`, `test_pc_cancela_transferencia_preparando_destino`, `test_generacion_distinta_con_misma_epoca_se_rechaza`. |
| AC-25 | Cumple (servidor) | `test_movil_sin_autoridad_no_escribe`, `test_push_movil_sin_activar_no_consume_secuencia`; la PC no tiene camino para quitar el permiso offline (solo CLI con `--confirmar`). |
| AC-26 | Cumple (falta cámara en físico) | Backend: `test_ac26_qr_un_solo_uso_y_vencido`, `test_confirmacion_simultanea_del_mismo_codigo_de_vinculo`. Escritorio dibuja el QR y permite revocar el vínculo; móvil lo escanea o lo escribe y llama a `/confirmar`. E2E real de Android: token inválido, PC genera token, móvil confirma y la reutilización se rechaza. La lectura con cámara en teléfono físico queda pendiente. |
| AC-27 | Cumple (falta dispositivo) | Servidor y PC: pruebas reales con e2e WebSocket. Móvil: `LectorRemotoTest`, `TiempoRealTest` y el E2E real de Android (`TiempoReal` + `LectorRemoto` contra uvicorn: start, ready, barcode, ACK y stop). Falta repetirlo en un teléfono físico. |
| AC-28 | Pendiente | Ciclo de vida de la app, permisos de cámara, force-stop: requiere dispositivo Android físico. FCM no configurado (recurso remoto). |
| AC-29 | Parcial | `test_etiquetas_pdf`, `test_comprobante_interno_pdf`. Imprimir y escanear el Code128 impreso, y compartir desde el SO: prueba manual pendiente. |
| AC-30 | Cumple | `test_exportacion_inventario_xlsx`, `test_excel_no_escribe_formulas_desde_texto`; botón de exportar en escritorio. Historial local: `podaVentasSincronizadasConSusDetallesYPagosSinTocarLasLocales` (30 días, sin ventas locales pendientes) y bootstrap con ventas de 30 días. |
| AC-31 | Cumple | Auditoría append-only (`test_rol_runtime_sin_delete_y_append_only_sin_update`), runtime sin DDL (`test_rol_runtime_no_puede_crear_tablas`), `test_ac31_logs_sin_secretos`; pantalla Actividad de solo lectura. |
| AC-32 | Pendiente | Backup semanal y restauración aislada: fase 10 (infraestructura de producción). Existe `restauracion-nueva-generacion` (`test_cli_nueva_generacion_revoca_sesiones`). |
| AC-33 | Parcial | Línea base local con 10 000 SKU (§3). La latencia de escaneo con red y teléfono especificados no se midió: no se afirma SLA. |
| AC-34 | Parcial | Linux: build y pruebas. Windows (build, instalación limpia, smoke) y APK en dispositivo real: pendientes por falta de runner Windows y de teléfono. |
| AC-35 | Cumple | `test_openapi_declara_error_uniforme_en_todas_las_operaciones`, `test_error_de_schema_usa_el_sobre_uniforme`, `test_ejemplo_valida_contra_schema`; contrato WS en ADR-0007 y su uso real en escritorio (e2e). |

## 3. Carga (AC-33, línea base local)

`scripts/carga_local.sh` con 10 000 SKU en PostgreSQL 17 local, uvicorn de un proceso,
misma máquina. Es una línea base, no un SLA: no incluye red móvil ni teléfono.

| Medida | n | p50 | p95 | p99 | máx |
|---|---|---|---|---|---|
| Identificación por código (`/codigos/buscar`) | 1000 | 10,33 ms | 12,05 ms | 13,39 ms | 60,63 ms |
| Búsqueda por texto (`/productos?buscar`) | 300 | 32,0 ms | 46,75 ms | 48,43 ms | 51,2 ms |

Alta de los 10 000 productos por API: 322,6 s (unos 32 ms por producto).

## 4. Android (fase 5)

Detalle en `mobile/INFORME_FASE_5.md` (fases 5 y 5b). Hecho y probado en JVM (Robolectric,
Room en memoria, MockWebServer):

- Sincronización B+P, cola inmutable, fencing, transferencias en ambos sentidos,
  conflictos (ADR-0002) y operaciones de época anterior (ADR-0003 C: resellar o
  declarar no ocurrida).
- Venta offline, alta y edición de catálogo offline, entradas y conteos con ID
  determinista del ajuste (vector compartido con Python).
- Devoluciones y anulaciones online con aptas/dañadas y motivo.
- PIN local con hash y espera creciente; cliente WebSocket y lector remoto (ADR-0007),
  éxito solo con ACK; notificaciones locales de stock; comprobante y etiquetas PDF.
- E2E contra el backend real: venta, devolución, anulación y transferencias.

Sin probar: cámara, Keystore, FileProvider, notificaciones y vibración en un dispositivo
real; WebSocket del móvil contra el backend real. `GENERAR_CODIGO` offline está
bloqueado por contrato (el servidor asigna el código).

## 5. Hallazgos de esta auditoría

| # | Severidad | Hallazgo | Estado |
|---|---|---|---|
| F9-01 | P2 | ITF aceptaba dígitos Unicode no ASCII (Python `isdigit`). | Corregido; vectores ampliados (Python, Dart). |
| F9-02 | P2 | El WebSocket rechazaba antes del `accept`: el cliente solo veía HTTP 403 y no podía distinguir token vencido de contraseña temporal. | Corregido (ADR-0007: 4401/4403 tras aceptar). |
| F9-03 | P3 | "Anular" se ofrecía en ventas con devoluciones parciales, que el servidor rechaza. | Corregido en escritorio. |
| F9-04 | P3 | Exportación Excel sin botón en escritorio. | Corregido. |
| F9-05 | P1 | Anular en escritorio reingresaba todo el stock con un motivo fijo (RN-34). | Corregido: pide motivo y unidades dañadas. |
| F9-06 | P1 | Altas comerciales de escritorio con ID nuevo en cada intento: una respuesta perdida más un reintento duplicaban el efecto (RN-67). | Corregido y persistido: clave, ID y contenido incierto se guardan en `operaciones_inciertas.json` antes de enviar (vigencia 7 días), así el reintento tras reiniciar usa el mismo ID y el servidor devuelve el recibo. Pruebas en `reintento_comercial_test` e `inciertas_persistencia_test`. |
| F9-07 | P2 | La anulación publicaba la venta como `DEVUELTA_TOTAL` en el feed. | Corregido (`test_anulacion_publica_venta_anulada_en_el_feed`). |
| F9-08 | P2 | Dos confirmaciones simultáneas del QR podían dar 500 por el índice único. | Corregido con `FOR UPDATE`. |
| F9-09 | P3 | El hub no cerraba el socket si fallaba el aviso; el escritorio reconectaba tras 4000; Dart truncaba decimales. | Corregidos. |
| F9-10 | P2 | Tokens del escritorio sin cifrar en Windows. | Pendiente: necesita dependencia de almacenamiento seguro y prueba en Windows. |
| F9-11 | Decisión | La base del conteo se toma al registrar la cuenta (H-22). Una cuenta tecleada después de una venta posterior al conteo físico infla el stock. | Se mantiene la decisión H-22. Resuelto con aviso en escritorio y móvil: la fila y el diálogo de confirmación indican cuántos productos cambiaron de stock (`stockCambioEnConteo`), sin bloquear la confirmación. |
| F9-12 | P2 | Vinculación QR sin interfaz completa: escritorio sin QR dibujado y móvil sin pantalla de vinculación. El escáner remoto no se puede usar de punta a punta. Se había marcado AC-26 como Cumple mirando solo el backend. | Corregido: QR y revocación en escritorio, pantalla «Vincular con PC» en móvil y pasos de vinculación en el E2E real de Android. La cámara en teléfono físico sigue pendiente. |

## 6. Pendientes para cerrar el MVP

1. Pruebas en un dispositivo Android real: cámara, Keystore, PDF compartido, notificaciones y lector remoto con la PC.
2. Build, instalación limpia y smoke en Windows; almacenamiento seguro de tokens (F9-10).
3. Pruebas manuales de impresión: Code128 impreso y escaneado.
4. Fase 10 (despliegue y backups, AC-32): requiere autorización explícita.
