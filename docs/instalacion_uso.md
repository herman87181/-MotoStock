# Instalación y uso — MotoStock Lite

## 1. Instalación en Linux

### Opción A: paquete compilado

La entrega incluye el bundle de Linux en:

```
desktop/build/linux/x64/release/bundle/
```

Se puede ejecutar directamente:

```bash
./desktop/build/linux/x64/release/bundle/motostock_lite
```

Para moverlo de carpeta, copia el bundle completo (el ejecutable depende de
`lib/` y `data/`). No separes el binario de esas carpetas.

Dependencias del sistema habituales en Debian/Ubuntu:

```bash
sudo apt install libgtk-3-0 libblkid1 liblzma5
```

### Opción B: desde el código

```bash
cd desktop
flutter pub get
flutter run -d linux
```

## 2. Instalación en Windows

### Opción A: descargar el ejecutable desde GitHub (un solo comando)

El flujo `.github/workflows/windows-release.yml` compila la aplicación en
GitHub Actions (`windows-latest`) y publica la release `windows-latest` con el
archivo `MotoStock-Lite-Windows-x64.zip`.

En PowerShell:

```powershell
irm https://raw.githubusercontent.com/herman87181/-MotoStock/motostock-lite/scripts/instalar_windows.ps1 | iex
```

En `cmd`:

```cmd
powershell -NoProfile -ExecutionPolicy Bypass -Command "irm https://raw.githubusercontent.com/herman87181/-MotoStock/motostock-lite/scripts/instalar_windows.ps1 | iex"
```

El comando descarga la última compilación, la instala en
`%LOCALAPPDATA%\Programs\MotoStockLite` y abre `motostock_lite.exe`. Si el
repositorio tiene otro propietario o nombre, define `MOTOSTOCK_REPO` (por
ejemplo `usuario/repositorio`) antes de ejecutarlo.

La descarga directa del zip está en:

```text
https://github.com/herman87181/-MotoStock/releases/latest/download/MotoStock-Lite-Windows-x64.zip
```

### Opción B: compilar desde el código

Requisitos: Windows 10/11, Flutter estable y Visual Studio 2022 con el paquete
“Desktop development with C++”.

```powershell
cd desktop
flutter pub get
flutter run -d windows
```

Para generar el ejecutable:

```powershell
flutter build windows --release
```

El resultado queda en `desktop\build\windows\x64\runner\Release\`. Copia toda la
carpeta `Release`; el `.exe` necesita las DLL y la carpeta `data`.

> La compilación de Windows se automatiza en GitHub Actions; en el entorno
> Linux de entrega no se ejecutó. No se declara verificada en un equipo Windows
> hasta probarla allí.

## 3. Primer uso

1. Abre la aplicación. La base de datos se crea automáticamente en la carpeta
   persistente de datos.
2. Ve a **Categorías** y crea las categorías necesarias (por ejemplo, Frenos,
   Motor, Eléctrico).
3. Ve a **Productos** y registra cada repuesto con nombre, categoría, precio de
   venta y stock inicial. El código interno se genera solo (`P000001`,
   `P000002`, …).
4. Configura un **stock mínimo** si quieres recibir alertas de reposición.
5. Usa **Inventario** para consultar existencias, ver el kardex y registrar
   entradas, salidas o ajustes.
6. Revisa **Inicio** para ver el resumen y las alertas.
7. En **Configuración**, cambia el nombre del negocio y guarda copias de
   seguridad periódicas.

## 4. Reglas de uso

- El stock se modifica **solo** con movimientos: stock inicial, entrada, salida
  o ajuste.
- Las salidas y los ajustes exigen un motivo.
- El stock resultante no puede ser negativo.
- Las cantidades son enteras y los importes se guardan en céntimos.
- El código interno de un producto no cambia.
- Los movimientos confirmados no se editan ni se eliminan.
- Un producto se desactiva lógicamente; su historial se conserva.
- No se puede desactivar una categoría que tenga productos activos. Primero
  reasigna o desactiva esos productos.
- Los nombres de categoría no se repiten (sin distinguir mayúsculas).

## 5. Dónde están los datos

La ruta exacta aparece en **Configuración → Datos locales**. Referencia:

- Linux: `~/.local/share/com.motostock.lite/motostock.db`
- Windows: `%APPDATA%\com.motostock\motostock_lite\motostock.db`

La base usa WAL, por lo que pueden existir `motostock.db-wal` y
`motostock.db-shm` mientras la aplicación está abierta. No los borres con la
aplicación abierta.

## 6. Problemas frecuentes

- **No abre o no guarda**: verifica permisos de escritura en la carpeta de datos.
- **La copia falla**: elige otra carpeta con permisos de escritura; no elijas la
  misma base de datos en uso.
- **Windows no compila**: confirma que Visual Studio tenga las herramientas de
  escritorio C++ y que estés en una terminal con Flutter disponible.
