# MotoStock Lite

Gestor de inventario **completamente local** para una tienda de repuestos de
motocicleta. Funciona en escritorio Linux (y está preparado para Windows) con
Flutter y SQLite. No usa internet, servidores, cuentas, sincronización ni
servicios externos.

## Alcance

- Panel de inicio con resumen del inventario y alertas de stock.
- Registro, edición y desactivación lógica de productos.
- Creación, edición y desactivación de categorías.
- Precios de venta en céntimos enteros.
- Entradas, salidas y ajustes justificados de inventario.
- Consulta de existencias, búsqueda de productos y kardex.
- Alertas de stock bajo y agotado.
- Copia de seguridad local consistente y verificación de integridad.

Fuera de alcance: ventas, pagos, devoluciones comerciales, clientes, fiados,
caja, facturación electrónica, Android, FastAPI, PostgreSQL, Supabase, Render,
WebSockets, QR, escaneo remoto, sincronización, inicio de sesión, etiquetas PDF,
exportación a Excel y control entre dispositivos.

## Requisitos

- Flutter estable (probado con Flutter 3.50.2 / Dart 3.14.2).
- Linux: CMake, Ninja, clang y GTK 3 (`libgtk-3-dev`).
- Windows: Visual Studio 2022 con “Desktop development with C++”.
- No se requiere base de datos externa.

## Ejecutar desde el código fuente

```bash
cd desktop
flutter pub get
flutter run -d linux
```

En Windows:

```powershell
cd desktop
flutter pub get
flutter run -d windows
```

## Compilar

Linux:

```bash
cd desktop
flutter build linux --release
```

El ejecutable queda en `desktop/build/linux/x64/release/bundle/`.

Windows (preparado, no verificado en este entorno Linux):

```powershell
cd desktop
flutter build windows --release
```

El resultado queda en `desktop/build/windows/x64/runner/Release/`.

## Descargar el ejecutable de Windows desde GitHub

El flujo [`.github/workflows/windows-release.yml`](.github/workflows/windows-release.yml)
compila y prueba la aplicación en `windows-latest` al hacer push a la rama
`motostock-lite` o a una etiqueta `v*`, y publica el paquete
`MotoStock-Lite-Windows-x64.zip` (con su `.sha256`) en la release
`windows-latest`.

En una PC Windows, desde PowerShell, se descarga, instala en
`%LOCALAPPDATA%\Programs\MotoStockLite` y se abre con un solo comando:

```powershell
irm https://raw.githubusercontent.com/herman87181/-MotoStock/motostock-lite/scripts/instalar_windows.ps1 | iex
```

Desde `cmd`:

```cmd
powershell -NoProfile -ExecutionPolicy Bypass -Command "irm https://raw.githubusercontent.com/herman87181/-MotoStock/motostock-lite/scripts/instalar_windows.ps1 | iex"
```

Si el repositorio tiene otro propietario o nombre, define `MOTOSTOCK_REPO`
antes del comando:

```powershell
$env:MOTOSTOCK_REPO = "usuario/repositorio"
irm https://raw.githubusercontent.com/usuario/repositorio/motostock-lite/scripts/instalar_windows.ps1 | iex
```

## Datos

La base SQLite se guarda en la carpeta persistente de datos de la aplicación,
nunca en una carpeta temporal ni junto al ejecutable. La ruta exacta se muestra
en **Configuración → Datos locales**. Referencia habitual:

- Linux: `~/.local/share/com.motostock.lite/motostock.db`
- Windows: `%APPDATA%\com.motostock\motostock_lite\motostock.db`

Se activan claves foráneas y modo WAL. El stock nunca puede ser negativo y todo
cambio de existencias queda registrado como movimiento inmutable.

## Copia de seguridad y restauración

En **Configuración → Copia de seguridad** pulsa el botón y elige la ubicación.
La copia se genera con `VACUUM INTO` (instantánea consistente aunque la base
esté abierta y use WAL) y se verifica con `PRAGMA integrity_check` antes de
entregarla. No se copian a mano los archivos `-wal`/`-shm`.

El procedimiento de restauración está en
[docs/respaldo_restauracion.md](docs/respaldo_restauracion.md).

## Pruebas

```bash
cd desktop
flutter analyze
flutter test
flutter build linux --release
```

Los resultados reales de la entrega se registran en
[docs/pruebas.md](docs/pruebas.md).

## Documentación

- [Instalación y uso](docs/instalacion_uso.md)
- [Respaldo y restauración](docs/respaldo_restauracion.md)
- [Pruebas](docs/pruebas.md)
- [Decisión de arquitectura Lite](docs/decisiones/ADR-Lite-001-arquitectura.md)
