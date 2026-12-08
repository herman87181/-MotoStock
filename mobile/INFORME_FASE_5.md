# Informe de fase 5: cliente Android

Fecha: 2026-12-07. Alcance: solo `mobile/`. No se tocó `backend/`, `desktop/`, `docs/`, `contracts/` ni `scripts/`. No se hizo commit ni push. No se usó la base de pruebas del backend ni sudo.

## Resultado

La app nativa (Kotlin, Compose Material 3, Room, WorkManager) compila e implementa el contrato 1.1:

- capa de red y DTOs;
- base local B + P, con la cola de operaciones;
- motor de sincronización y autoridad, con transferencias en los dos sentidos;
- resolución de conflictos;
- escaneo local con CameraX y ML Kit;
- pantallas en español.

Resultados de la verificación:

| Comando (desde `mobile/`) | Resultado |
|---|---|
| `./gradlew :app:testDebugUnitTest --rerun` | **BUILD SUCCESSFUL**: 46 pruebas, 0 fallos, 0 errores, 0 omitidas. Conteo tomado de `app/build/test-results/testDebugUnitTest/*.xml`. |
| `./gradlew :app:lintDebug` | **BUILD SUCCESSFUL**: 0 errores y 4 avisos (detalle abajo). |
| `./gradlew :app:assembleDebug` | **BUILD SUCCESSFUL**: `app/build/outputs/apk/debug/app-debug.apk` (42 MB; incluye el modelo de ML Kit). |

No se ejecutó en un dispositivo ni en un emulador. No hay pruebas instrumentadas (`androidTest`).

### Pruebas por clase

| Clase | Pruebas | Qué cubre |
|---|---|---|
| `VectoresCompartidosTest` | 4 | Lee `contracts/vectores_compartidos.json`: `reparto_descuento`, `importe_devolucion`, `validacion_codigos` (18 casos) y `equivalencias_codigo` (6 casos). |
| `DineroTest` | 3 | Reparto sin desbordamiento (BigInteger), descuento inválido, formato y parseo de S/ sin coma flotante. |
| `CodigosTest` | 2 | Delimitadores de transporte, espacios y caracteres de control, códigos internos `MS-…` y `V-…`. |
| `JsonCanonicoTest` | 2 | El hash de la operación del ejemplo `push` es igual al de `hash_operacion` de Python. También los escapes de `json.dumps(ensure_ascii=False)`. |
| `ReglasVentaTest` | 2 | La venta del contrato y las reglas de pago, descuento, stock y total cero del servidor. |
| `ControlLocalTest` | 7 | La máquina de estados de autoridad: secuencia, activación, respuesta perdida, congelado, generación, liberado y cancelación. |
| `FiltroEscaneoTest` | 3 | El antirrebote por desaparición y reingreso, no por temporizador. |
| `ApiClienteTest` | 6 | Con MockWebServer: login, refresh rotativo ante 401, sobre de error y `Retry-After`, sin red = resultado incierto, las 3 cabeceras de mutación y los parámetros de pull. |
| `ContratoDtosTest` | 5 | Los campos de 55 DTOs coinciden con `contracts/openapi.json` (incluidos los requeridos). Los ejemplos de `ejemplos.json` hacen ida y vuelta. No hay Double ni Float. |
| `SincronizacionTest` | 12 | Room real (Robolectric, SQLite en memoria) con un servidor falso. Detalle abajo. |

`SincronizacionTest` comprueba:

- la venta offline atómica (y que una venta rechazada no deja nada a medias);
- que sin autoridad no se registra nada;
- que push y pull no cuentan el stock dos veces;
- la respuesta perdida: se reintenta con el mismo ID y un pull anterior al ACK no duplica;
- que un conflicto detiene la cola sin borrar nada;
- que el fencing deja la operación como «pendiente de otra época»;
- el paso móvil→PC: congela, drena y queda LIBERADO antes de enviar el release;
- la cancelación en drenaje, que abre una época nueva;
- el paso PC→móvil cuando se pierde la respuesta de `activate`;
- que no se aplica un bootstrap destructivo si hay pendientes;
- el alta offline de un producto con prefijo y códigos;
- el conteo, con detección de `VERSION_STOCK_OBSOLETA`.

**Robolectric corre con `@Config(sdk = [34])`**: Robolectric 4.18.1 exige Java 21 para emular SDK 36 y el proyecto usa JDK 17 desde fase 0. Es solo el runtime emulado de las pruebas; la app compila contra SDK 37.

### Avisos de lint que quedan (4, ningún error)

- `NewerVersionAvailable`: los plugins Kotlin compose y serialization 2.4.21 tienen la 2.5.0. `AndroidGradlePluginVersion`: Gradle 9.6.0 tiene la 9.9.3. No se suben porque la combinación AGP/Kotlin/Gradle se fijó y verificó en fase 0.
- `MissingApplicationIcon`: falta el ícono de la app porque no hay arte aprobado.

Se corrigieron los demás avisos: `UseKtx`, `ApplySharedPref` (el commit síncrono de los tokens es intencional y está comentado) y `AutoboxingStateCreation`.

## Aviso del coordinador aplicado (vectores ITF)

Durante la fase, el backend pasó a exigir dígitos ASCII para ITF y se añadieron casos a `vectores_compartidos.json`. `Codigos.kt` ahora usa `c in '0'..'9'` para ITF, igual que para EAN y UPC. Se quitó la comprobación Unicode `Character.isDigit`. Las 4 pruebas de vectores pasan con el archivo actualizado (18 casos de validación y 6 de equivalencia). No se editó el archivo de vectores.

## Dependencias

Están en `mobile/VERSIONES.md`, cada una con la URL del `maven-metadata.xml` oficial que se consultó:

- Room 2.8.5 con KSP 2.3.15
- WorkManager 2.12.0
- CameraX 1.7.0
- ML Kit barcode-scanning 17.3.0
- Navigation Compose 2.10.2
- Lifecycle ViewModel Compose 2.11.1
- OkHttp 5.5.1
- kotlinx-serialization 1.13.0 (plugin 2.4.21)
- Para pruebas: MockWebServer3 5.5.1, coroutines-test 1.11.0, Robolectric 4.18.1, androidx.test:core 1.7.0, room-testing 2.8.5 y work-testing 2.12.0

`security-crypto` no se usa: los tokens se cifran con AES-GCM y una clave de Android Keystore.

## Archivos

Archivos modificados:
- `mobile/gradle/libs.versions.toml`
- `mobile/build.gradle.kts`
- `mobile/app/build.gradle.kts`: plugins, dependencias, `BuildConfig.API_URL_PREDETERMINADA` (por defecto `http://10.0.2.2:8000/api/v1/`, configurable con `-Pmotostock.apiUrl=`), HTTP en claro solo en debug y ruta de `contracts/` para las pruebas.
- `mobile/app/src/main/AndroidManifest.xml`: permisos INTERNET, ACCESS_NETWORK_STATE y CAMERA (cámara opcional), `Application`, sin backup.
- `mobile/app/src/main/java/com/motostock/mobile/MainActivity.kt`

Archivos nuevos (paquete `com.motostock.mobile`):

| Ruta | Contenido |
|---|---|
| `MotoStockApp.kt` | Contenedor de dependencias y programación de la sincronización. |
| `dominio/Dinero.kt` | Reparto del descuento, importe de devolución, formato y parseo (Long en céntimos y BigInteger). |
| `dominio/Codigos.kt` | Réplica de `backend/app/core/codigos.py`. |
| `dominio/JsonCanonico.kt` | JSON canónico y SHA-256, igual que `hash_operacion`. |
| `dominio/ControlLocal.kt` | Estados SIN_PERMISO, ACTIVO, CONGELADO, LIBERADO y ACTIVACION_PENDIENTE, con la reconciliación. |
| `dominio/Venta.kt` | Reglas de venta del servidor replicadas en local. |
| `red/Dtos.kt`, `red/ApiCliente.kt` | DTOs, cliente OkHttp, refresh rotativo serializado, `ApiError` y cabeceras de mutación. |
| `seguridad/AlmacenSeguro.kt` | Tokens cifrados con Keystore. |
| `datos/Entidades.kt`, `datos/Dao.kt`, `datos/BaseDatos.kt` | Esquema Room v1, exportado en `app/schemas/.../1.json`. |
| `datos/RepositorioLocal.kt` | Venta, entrada, alta de producto y categoría, y conteos: cada uno en una sola transacción Room. |
| `datos/Sincronizador.kt` | Bootstrap, pull, push, control, transferencias y conflictos. |
| `datos/TrabajoSync.kt` | Worker único. |
| `escaner/FiltroEscaneo.kt`, `escaner/VistaEscaner.kt` | Antirrebote y vista de cámara. |
| `ui/ModeloApp.kt`, `ui/Comunes.kt`, `ui/pantallas/*.kt` | Pantallas Sesion, Catalogo, Ventas y Mas. |
| `res/xml/reglas_extraccion.xml` | Excluye la base y la sesión del backup y de la transferencia entre equipos. |
| Pruebas en `app/src/test/java/com/motostock/mobile/` | `Contratos.kt`, `dominio/*Test.kt`, `escaner/FiltroEscaneoTest.kt`, `red/*Test.kt`, `datos/ServidorFalso.kt` y `datos/SincronizacionTest.kt`. |
| `mobile/VERSIONES.md`, `mobile/INFORME_FASE_5.md` | Versiones de dependencias y este informe. |

## Qué está hecho

1. **Red**
   - Dinero siempre en `Long` (céntimos); un test lo comprueba en todos los DTOs.
   - Login y refresh rotativo con un Mutex: si otro hilo ya rotó el token, se reutiliza ese.
   - El logout se bloquea en local si hay pendientes o si el móvil tiene la autoridad.
   - Sobre de error uniforme, `Retry-After`, 403 `CAMBIO_PASSWORD_REQUERIDO` (la pantalla obliga a cambiar la contraseña).
   - Sin respuesta del servidor, el error es `SIN_CONEXION`, que significa resultado incierto, no fallido.
   - Los logs nunca incluyen tokens, contraseñas ni cuerpos.
2. **Room**
   - **B**: categorías, productos (`stock_base`, `version_stock`), códigos, ventas de 30 días con detalles y pagos, y conteos con detalles.
   - **P**: la tabla `operaciones` es inmutable. Guarda ID, tipo, época, secuencia (única por época), generación, fecha del dispositivo, contenido canónico, hash, estado, intentos, error, recibo y `cursor_recibo`. A su lado, `efectos_pendientes` guarda los deltas de stock.
   - **Estado local**: autoridad, época, generación, transferencia, secuencia, cursor, prefijo y contadores.
   - Stock proyectado = B + Σ efectos.
   - Las ventas locales se conservan aunque tengan más de 30 días.
3. **Sincronización**
   - Bootstrap transaccional, negado si hay pendientes. `activate-inicial` explícito.
   - Pull por páginas de grupos completos; cada página y su cursor se aplican en una transacción.
   - El efecto local se retira una sola vez: por ACK (`cursor_final` ≤ cursor local) o, si el pull llega antes, por la entidad marcadora (`venta` u `operacion_inventario` con el mismo ID).
   - Push ordenado por (época, secuencia), en lotes, siempre con el mismo ID. Se detiene en el primer CONFLICTO o RECHAZADA.
   - NO_PROCESADA por fencing deja la operación en PENDIENTE con el mensaje «Pendiente de otra época».
   - Solo se envía la cola de la época y la generación vigentes. Las demás quedan marcadas `EPOCA_ANTERIOR` y visibles; nunca se borran.
   - WorkManager: trabajo único con restricción de red, backoff exponencial y jitter inicial, más uno periódico de 15 min. Además se sincroniza al volver al primer plano, tras cada operación y con un botón manual. Un Mutex garantiza un solo drenador.
4. **Transferencias y conflictos**
   - Móvil→PC: solicitud, congelado durable, drenado, comprobación de recibos de toda la época, LIBERADO persistido antes del `release`, `release` con `secuencia_final` y `cursor_aplicado`, y reintento con el mismo `transferencia_id`.
   - PC→móvil: pull hasta `cursor_requerido`, ACTIVACION_PENDIENTE durable, `activate`, y ACTIVO solo con confirmación (directa o consultando `status`).
   - `cancel` en DRENANDO_MOVIL.
   - Pantalla de conflictos con las 3 acciones de ADR-0002 y los `datos` por tipo:
     - `VINCULAR_RECIBO`: `{recibo_id}`.
     - `REGISTRAR_RECONCILIADA`: `{}` para venta o entrada; `{contenido}` para las demás.
     - `DECLARAR_NO_OCURRIDA`: `{confirmar_sin_efecto_fisico:true}` para venta o entrada.
   - Un conflicto resuelto pasa a ACK y se integra cuando el pull alcanza su cursor.
5. **UI**: navegación inferior Inicio, Productos, Escanear, Ventas y Más.
   - Inicio: banner de autoridad y sincronización (última sync, pendientes, conflictos) y alertas de agotados o bajo mínimo.
   - Productos: catálogo con búsqueda y stock proyectado. Alta de producto con código interno offline `MS-{prefijo}-NNNNNN` en CODE_128, códigos de fábrica escaneados y categoría nueva.
   - POS: carrito único, cantidades, descuento fijo, pagos EFECTIVO/YAPE/PLIN combinables, vuelto y total cero confirmado. El botón se deshabilita mientras guarda. El aviso «pendiente de sincronización» se distingue del de error.
   - Historial: estado de sincronización de cada venta local y detalle con el aviso de comprobante interno.
   - Inventario: entrada de varios productos y conteo general o parcial (cuenta, confirmar, cancelar).
   - Dispositivos y control, Sincronización y cola, Resumen del día (REST) y Configuración (servidor, contraseña, cerrar sesión).
6. **Escaneo**
   - CameraX + ML Kit con modelo incluido; la cámara solo se pide y usa en primer plano.
   - Antirrebote por desaparición durante N cuadros y reingreso.
   - Validación idéntica a la del backend.
   - Un escaneo solo identifica el producto; vender o ingresar exige un botón.
7. **Dinero**: reglas idénticas a Python, comprobadas con los vectores compartidos.

## Qué no está hecho

- Pruebas instrumentadas y ejecución en un dispositivo o emulador. No se comprobó la cámara real, Keystore real, WorkManager real ni el permiso de cámara.
- Prueba de punta a punta contra el backend real. Solo hay servidor falso; no se tocó la base del backend.
- Comprobante PDF y compartir por el selector del sistema, y etiquetas PDF (docs/09).
- Notificaciones locales de stock. Hay un panel de alertas, pero no notificaciones.
- Devoluciones y anulaciones desde el móvil.
- Edición, desactivación y asociación de códigos offline. Los tipos de operación existen en el contrato, pero no hay pantalla ni repositorio.
- Ícono de la app.
- Migraciones Room: solo existe la versión 1. No hay `fallbackToDestructiveMigration`, a propósito, para no perder la cola.
- Lista paginada de conflictos. Se lee la primera página del servidor (50).

## Limitaciones y riesgos (para revisar en el hilo principal)

1. **Cancelar en DRENANDO_MOVIL cambia la época** (ADR-0003 B). Las operaciones de la época anterior que aún no se hayan enviado quedarían huérfanas. Por eso el móvil drena antes de cancelar y se niega a hacerlo si queda alguna sin recibo. Conviene que el backend también lo valide.
2. **Release rechazado estando LIBERADO** (por ejemplo `SECUENCIA_INCOMPLETA`): el móvil no recupera el permiso por sí solo. La salida es `cancel` (época nueva), que la UI permite mientras el servidor siga en DRENANDO_MOVIL.
3. **El ajuste de un conteo confirmado se integra solo por ACK.** Su ID lo genera el servidor con `uuid5`, así que el pull no lo reconoce como marcador. Si el pull llega antes que el ACK, el stock proyectado puede contar el ajuste dos veces durante ese intervalo, hasta el siguiente push que devuelve el recibo.
4. **Pull de conteos**: se ignora el snapshot de un conteo si hay operaciones sin confirmar cuyo contenido menciona su ID (búsqueda `LIKE` por UUID). Es conservador, pero heurístico.
5. **Se asume que `ConflictoItem.id` es el ID de la operación**, tanto al resolver como al consultar `GET /sync/operations/{id}` después. Hay que confirmarlo con el backend.
6. **`REGISTRAR_RECONCILIADA` en tipos no comerciales** reenvía el `contenido` original sin editar. No hay un editor de corrección.
7. **Los DTOs omiten los nulos opcionales** (`explicitNulls = false`). Con `extra="forbid"` funciona, pero el hash se calcula sobre exactamente lo que se envía.
8. **Robolectric emula SDK 34.** El comportamiento específico de SDK 36/37 no está probado.
9. **HTTP en claro solo en debug**: release exige HTTPS. La URL por defecto apunta al emulador (`10.0.2.2`).

## Siguiente paso recomendado

1. Prueba de integración del móvil contra el backend local, con un script `scripts/android_*`, cuando la base de pruebas esté libre: bootstrap, `activate-inicial`, venta offline, push y pull, y la transferencia móvil→PC con la app de escritorio.
2. Prueba en un dispositivo real del escaneo y del Keystore.
3. Comprobante PDF y su compartición.

## Fase 5b

Estado por tarea (ADR-0003 C, ADR-0007 y contratos vigentes; sin tocar `backend/`, `desktop/`, `docs/` ni `contracts/`).

| # | Tarea | Estado |
|---|-------|--------|
| 1 | Operaciones EPOCA_ANTERIOR: resellar (solo sin recibo, consulta `GET /sync/operations/{id}`) o declarar no ocurrida (sin efecto, se conserva el registro). Sección "Pendientes de otra época" en Más | Hecho |
| 2 | PIN local opcional (PBKDF2 210k, espera tras 3 fallos, bloqueo por inactividad/manual, "Olvidé mi PIN"); no toca sesión, cola ni autoridad | Hecho |
| 3 | Cliente WebSocket (ADR-0007: ping 25 s, backoff con jitter, 4000/4001/4401/4403) y lector remoto (éxito solo tras ACK, ID estable por lectura) | Hecho |
| 4 | Devoluciones y anulaciones (solo REST, ACTIVO, ID e Idempotency-Key deterministas, aptas antes que dañadas, motivo obligatorio, fórmula `importe_devolucion`) | Hecho |
| 5 | Notificaciones locales de stock (sin FCM; solo cuando el nivel empeora) | Hecho |
| 6 | Comprobante PDF interno no tributario y etiquetas PDF (A4 3x8, ZXing solo codifica) | Hecho (el dibujo del PDF no se prueba en JVM: Robolectric no soporta `PdfDocument`) |
| 7 | Edición/desactivación offline de productos; asociar/desactivar códigos | Hecho. `GENERAR_CODIGO` bloqueado: el servidor asigna el código |
| 8 | `scripts/android_e2e.sh` contra backend real sobre `motostock_test` | Hecho y en verde |

Archivos nuevos principales: `seguridad/{PinLocal,BloqueoApp,AlmacenValoresSeguro}.kt`, `red/TiempoReal.kt`, `escaner/{LectorRemoto,Retroalimentacion}.kt`, `dominio/{Devoluciones,AlertasStock}.kt`, `datos/ServicioDevoluciones.kt`, `notificaciones/NotificadorStock.kt`, `documentos/*`, `ui/pantallas/{Lector,Devolucion,Etiquetas}.kt`, `scripts/android_e2e.sh`, pruebas en `src/test/.../{seguridad,escaner,documentos,e2e}` y `datos/DevolucionesTest.kt`.

Hallazgos del revisor: P2-2 (stock fantasma de CREAR_PRODUCTO), P3-1, P3-3, P3-4, P3-10 y RN-55 confirmados y corregidos con prueba. P2-3 no se confirmó para ventas/entradas (el marcador se retira en la misma transacción que el snapshot); se corrigió para CREAR_PRODUCTO y se añadió prueba de pull paginado.

Hallazgos del E2E real (corregidos en el cliente):
- Los grupos de devolución publican la venta como `{id, estado}` (sin snapshot completo); el cliente fallaba al decodificar. Ahora aplica solo el estado y el fake del servidor refleja ese formato.
- Para una anulación, el feed del servidor lleva `DEVUELTA_TOTAL` (el cambio se registra antes de fijar `ANULADA`). El cliente toma `estado_venta` de la respuesta REST y trata ANULADA como terminal. Es un defecto del backend (fuera de mi alcance): un dispositivo nuevo que haga pull desde cero verá `DEVUELTA_TOTAL`. Pendiente de decisión del coordinador.

E2E (`scripts/android_e2e.sh`, puerto 8011, base `motostock_test` en 127.0.0.1:5433; se arrancó el contenedor `motostock-db-test-1` existente): login, activación inicial, categoría y producto offline, venta, devolución parcial, venta y anulación, transferencia móvil->PC (PC real vía API) y PC->móvil con venta offline. Resultado: 1 prueba, 0 fallos.

Conteo real (`app/build/test-results/testDebugUnitTest`): 100 pruebas, 0 fallos, 0 errores, 1 omitida (el E2E, que sin `MOTOSTOCK_E2E_URL` se omite; con el script corre y pasa). `:app:lintDebug`: 0 errores, 5 avisos (AGP/Gradle y Kotlin con versión más nueva, falta icono de aplicación, AutoboxingStateCreation). `:app:assembleDebug`: correcto.

Riesgos abiertos: espera del PIN basada en reloj de pared; un resellado coloca la operación al final de la secuencia de la nueva época; ediciones locales optimistas de producto pueden ser pisadas por un snapshot hasta que el servidor procese la operación; cámara, Keystore, FileProvider, notificaciones y vibración sin probar en dispositivo (no hay emulador); con cierre 4000 no se reconecta hasta volver a primer plano; el WebSocket solo funciona en primer plano (sin FCM); el E2E no cubre el lector remoto ni el WebSocket real contra el backend.

## Continuación de la interfaz móvil — 2026-12-08

Se completó la pasada visual de las pantallas Android sobre la navegación y los
flujos existentes: tema Material 3 claro/oscuro, componentes compartidos para
estados y tarjetas, navegación principal, acceso/actividad de sesión, catálogo,
lector remoto, POS, historial, inventario, sincronización y configuración. Se
mantuvieron los textos en español y las restricciones de autoridad, confirmación
explícita e idempotencia; no se añadieron funciones comerciales nuevas.

Al validar, el lector remoto no compilaba por un import `TipoChip` obsoleto; se
retiró. Verificación ejecutada desde `mobile/`:

| Comando | Resultado |
|---|---|
| `./gradlew :app:testDebugUnitTest` | 114 pruebas, 0 fallos, 0 errores; 1 omitida (E2E sin URL configurada) |
| `./gradlew :app:lintDebug` | Correcto; avisos no bloqueantes |
| `./gradlew :app:assembleDebug` | Correcto; APK debug generado |
| `git diff --check` | Sin errores de formato |

No se encontró dispositivo Android ni emulador conectado (`adb devices -l`).
Por tanto, el diseño está validado por compilación y lint, pero la revisión
visual táctil en pantalla real sigue pendiente.
