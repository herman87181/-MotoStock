# Versiones de dependencias Android (fase 5)

Comprobadas el 2026-12-07 en los metadatos oficiales de Maven (`maven-metadata.xml`, etiqueta `<release>`, solo versiones estables). Están fijadas en `gradle/libs.versions.toml`. Las versiones de fase 0 (AGP, Kotlin, Gradle, Compose BOM, core/activity/lifecycle) no se cambiaron.

| Dependencia | Versión | Fuente consultada |
|---|---|---|
| Android Gradle Plugin (fase 0) | 9.5.3 | ya fijada en fase 0 |
| Kotlin y plugin Compose (fase 0) | 2.4.21 | ya fijada en fase 0 |
| Plugin `org.jetbrains.kotlin.plugin.serialization` | 2.4.21 (igual que Kotlin) | https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-serialization/maven-metadata.xml |
| KSP `com.google.devtools.ksp` | 2.3.15 | https://repo1.maven.org/maven2/com/google/devtools/ksp/com.google.devtools.ksp.gradle.plugin/maven-metadata.xml |
| Room (`room-runtime`, `room-ktx`, `room-compiler`, `room-testing`) | 2.8.5 | https://dl.google.com/android/maven2/androidx/room/room-runtime/maven-metadata.xml |
| WorkManager (`work-runtime-ktx`, `work-testing`) | 2.12.0 | https://dl.google.com/android/maven2/androidx/work/work-runtime-ktx/maven-metadata.xml |
| CameraX (`camera-camera2`, `camera-lifecycle`, `camera-view`) | 1.7.0 | https://dl.google.com/android/maven2/androidx/camera/camera-camera2/maven-metadata.xml |
| ML Kit `com.google.mlkit:barcode-scanning` (modelo incluido) | 17.3.0 | https://dl.google.com/android/maven2/com/google/mlkit/barcode-scanning/maven-metadata.xml |
| Navigation Compose | 2.10.2 | https://dl.google.com/android/maven2/androidx/navigation/navigation-compose/maven-metadata.xml |
| Lifecycle ViewModel Compose | 2.11.1 | https://dl.google.com/android/maven2/androidx/lifecycle/lifecycle-viewmodel-compose/maven-metadata.xml |
| OkHttp | 5.5.1 | https://repo1.maven.org/maven2/com/squareup/okhttp3/okhttp/maven-metadata.xml |
| MockWebServer 3 (pruebas) | 5.5.1 | https://repo1.maven.org/maven2/com/squareup/okhttp3/mockwebserver3/maven-metadata.xml |
| kotlinx-serialization-json | 1.13.0 | https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-serialization-json/maven-metadata.xml |
| kotlinx-coroutines-test (pruebas) | 1.11.0 | https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-coroutines-test/maven-metadata.xml |
| Robolectric (pruebas) | 4.18.1 | https://repo1.maven.org/maven2/org/robolectric/robolectric/maven-metadata.xml |
| androidx.test:core (pruebas) | 1.7.0 | https://dl.google.com/android/maven2/androidx/test/core/maven-metadata.xml |
| ZXing `com.google.zxing:core` (solo codificación de barras para etiquetas PDF; Fase 5b) | 3.5.4 | https://repo1.maven.org/maven2/com/google/zxing/core/maven-metadata.xml (consultado 2026-12-08, `<release>`) |
| JUnit 4 (fase 0) | 4.13.2 | ya fijada en fase 0 |

## Decisiones

- **Sin `androidx.security:security-crypto`** (1.1.0 existe): los tokens se cifran con AES-256-GCM y una clave no exportable de Android Keystore (`seguridad/AlmacenSeguro.kt`). Así no se depende de una biblioteca que Google marcó como obsoleta.
- **ML Kit con modelo incluido** (`barcode-scanning`, no la variante de Play Services): escanea sin descargar nada y sin conexión.
- **Robolectric sobre SDK 34**: Robolectric 4.18.1 exige Java 21 para emular SDK 36, y el proyecto compila con JDK 17 (fase 0). Las pruebas de Room corren sobre el runtime emulado de SDK 34; la app se compila contra SDK 37.
- Lint avisa de versiones más nuevas: Kotlin 2.5.0 y Gradle 9.9.3. No se actualizan en esta fase porque AGP/Kotlin/Gradle se fijaron y verificaron juntos en fase 0. Subirlas sería un cambio aparte.
