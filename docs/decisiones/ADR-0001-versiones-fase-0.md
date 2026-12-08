# ADR-0001 — Versiones de la línea base de implementación

- **Estado:** Aceptada para fase 0, pendiente de auditoría independiente.
- **Fecha:** 2026-12-07
- **Decisores:** propietario del proyecto e implementación OpenCode.
- **Ámbito:** backend, PostgreSQL local, escritorio Flutter y Android nativo.

## Contexto

El repositorio contenía únicamente la especificación. La fase 0 exige diagnosticar
el equipo real, identificar herramientas ausentes y fijar versiones compatibles
comprobadas en documentación oficial, antes de crear migraciones o código comercial.

El equipo de desarrollo es Fedora Linux 45 con Docker 29.9.3 / Compose 5.7.0,
Python del sistema 3.15.2, JDK 17.0.21, Android SDK en `~/Android/Sdk` y sin
Flutter, Gradle, clang, cmake ni ninja instalados al inicio.

## Decisión

| Componente | Versión fijada | Fuente de verificación |
|---|---|---|
| Python backend | 3.13.16 (uv, `>=3.13,<3.14`) | Disponible localmente; soportado por FastAPI 0.165.2, SQLAlchemy 2.1.10 y psycopg 3.3.9 (clasificadores PyPI) |
| uv | 0.12.23 | `uv --version`; lockfile `backend/uv.lock` |
| FastAPI | 0.165.2 | PyPI `requires_python >=3.11`, clasificadores hasta 3.15 |
| Uvicorn | 0.56.0 | PyPI `requires_python >=3.11` |
| SQLAlchemy | 2.1.10 | PyPI `requires_python >=3.11`, clasificadores hasta 3.15 |
| Alembic | 1.20.1 | PyPI `requires_python >=3.10` |
| psycopg | 3.3.9 (`[binary]`) | PyPI `requires_python >=3.10`, clasificadores hasta 3.15 |
| Pydantic / settings | 2.14.4 / 2.16.4 | PyPI; resuelto en `uv.lock` |
| PostgreSQL local | 17.12 en `postgres:17-alpine` | Imagen Docker local; Supabase documenta PostgreSQL 17 en su plataforma |
| Flutter / Dart | 3.50.2 / 3.14.2 stable | JSON oficial de releases Flutter, publicado 2026-12-05 |
| qr_flutter / qr (escritorio) | 4.1.0 / 3.0.3 | pub.dev `qr_flutter` 4.1.0 (SDK >=2.19.6 <4.0.0, Flutter >=3.7.0); fijado en `desktop/pubspec.lock` |
| Android Gradle Plugin | 9.5.3 | Google Maven; notas oficiales AGP 9.5 |
| Gradle | 9.6.0 (wrapper) | Requisito mínimo de AGP 9.5; wrapper generado y fijado |
| JDK para Gradle | 17 (Temurin 17.0.21) | AGP 9.5 exige JDK 17 mínimo |
| Kotlin / KGP | 2.4.21 | Maven Central; AGP 9.5 acepta KGP >= 2.2.10 |
| Compose BOM | 2026.12.00 | Google Maven; Compose UI 1.13.1 |
| Android compileSdk | 37 con `compileSdkMinor = 2` | SDK Platform 37.2 instalado; Compose 1.13.1 exige APIs 37.1+ |
| Android build-tools | 36.0.0 | Valor por defecto de AGP 9.5 y presente en el SDK |
| Android minSdk / targetSdk | 26 / 37 | Decisión inicial de implementación |

## Justificación

- **Python 3.13 y no 3.15:** el sistema trae 3.15.2, pero el camino de seguridad
  necesita Argon2id (`argon2-cffi`), cuyos clasificadores oficiales en la fecha no
  incluían 3.15. Se elige 3.13, soportada por todas las dependencias del backend.
  Esto evita binarios compilados sin rueda y mantiene el entorno reproducible.
- **PostgreSQL 17:** coincide con la generación documentada por Supabase para
  producción. El contenedor local es 17.12; el `pg_dump` del host es 18.3 y no debe
  usarse para respaldos del servidor 17 sin verificar compatibilidad: en fase 1 se
  usará la herramienta `pg_dump` incluida en la imagen 17 correspondiente.
- **Flutter 3.50.2:** última estable al 2026-12-05, con Dart 3.14.2. Se instaló de
  forma local en `~/.local/share/flutter`, sin `sudo` ni cambios globales.
- **AGP 9.5.3 + Gradle 9.6.0:** AGP 9.5 exige Gradle 9.6.0, build-tools 36.0.0 y
  JDK 17. AGP 9 incorpora Kotlin integrado; por eso **no** se aplica el plugin
  `org.jetbrains.kotlin.android`, solo `org.jetbrains.kotlin.plugin.compose`.
- **compileSdkMinor 2:** el primer build falló porque Compose 1.13.1 exige compilar
  contra APIs 37.1 o superiores; se instaló `platforms;android-37.2` y se fijó
  `compileSdkMinor = 2`.
- **Android Studio JBR 25:** Flutter detecta el JBR 25 de Android Studio. Gradle se
  ejecuta con JDK 17 mediante `JAVA_HOME`/`java` del sistema para respetar AGP 9.5.
  En CI se fija Temurin 17.

## Consecuencias

- Los lockfiles (`backend/uv.lock`, `desktop/pubspec.lock`, Gradle wrapper) son
  parte del repositorio y deben actualizarse con revisión explícita.
- Las versiones de Flutter y Android se actualizan solo con un ADR nuevo y pruebas
  de build en Linux, Windows y Android.
- El backend no debe ejecutarse con Python 3.15 en esta fase.
- La base local principal y la de pruebas son PostgreSQL 17; no se usa SQLite para
  pruebas transaccionales del backend.
- Quedan pendientes de verificación: build Linux de Flutter (faltan clang, cmake,
  ninja y gtk3-devel), build Windows (requiere runner Windows) y prueba en
  dispositivo Android físico.

## Referencias consultadas

- Flutter releases: <https://storage.googleapis.com/flutter_infra_release/releases/releases_linux.json>
- qr_flutter: <https://pub.dev/packages/qr_flutter> (4.1.0, publicado con soporte Dart 3)
- Flutter desktop Linux: <https://docs.flutter.dev/platform-integration/desktop>
- AGP 9.5: <https://developer.android.com/build/releases/past-releases/agp-9-5-0-release-notes>
- Kotlin integrado AGP: <https://developer.android.com/build/migrate-to-built-in-kotlin>
- Gradle 9.6.0: <https://docs.gradle.org/9.6.0/release-notes.html>
- Compose BOM: <https://developer.android.com/develop/ui/compose/bom/bom-mapping>
- PostgreSQL: <https://www.postgresql.org/docs/17/>
- Supabase PostgreSQL: <https://supabase.com/docs/guides/database/overview>
- PyPI: <https://pypi.org/project/fastapi/>, <https://pypi.org/project/sqlalchemy/>, <https://pypi.org/project/psycopg/>
