# Resultados de pruebas — MotoStock Lite

Registro de comandos ejecutados realmente en el entorno de entrega
(Linux, Flutter 3.50.2 / Dart 3.14.2).

## Análisis estático

```bash
cd desktop
flutter analyze
```

Resultado: `No issues found!`

## Pruebas automatizadas

```bash
cd desktop
flutter test
```

Resultado: **24 pruebas aprobadas, 0 fallidas** (`All tests passed!`).

Distribución:

| Archivo | Pruebas | Qué cubre |
|---|---:|---|
| `test/repositorio_test.dart` | 21 | Esquema y versión, WAL, claves foráneas, configuración, categorías únicas, código interno autogenerado, stock inicial con movimiento, salida/ajuste sin stock negativo, atomicidad, inmutabilidad de movimientos, código y stock, bloqueo de categoría con productos activos, edición sin alterar stock, resumen y alertas, búsqueda y filtros, filtros de kardex global, tipos enteros y FK, copia `VACUUM INTO` + `integrity_check`, bloqueo de `UPDATE` directo de stock, reapertura de la base y restauración de una copia, conversión de céntimos. |
| `test/validaciones_test.dart` | 2 grupos (5 casos) | Validación de entrada/salida/ajuste y estado de stock. |
| `test/widgets_test.dart` | 3 | Componentes visuales, diálogo de confirmación y avisos. |

> La prueba de UI completa con base de datos se descartó porque el reloj
> simulado de `testWidgets` no completa las operaciones de I/O reales de
> SQLite. La lógica de datos se cubre con las pruebas reales de SQLite y la UI
> con pruebas de widgets aisladas.

## Compilación Linux

```bash
cd desktop
flutter build linux --release
```

Resultado:

```
✓ Built build/linux/x64/release/bundle/motostock_lite
```

El bundle ocupa ~26 MB en `desktop/build/linux/x64/release/bundle/`.

## Arranque real del ejecutable

Se ejecutó el binario release con `GDK_BACKEND=x11` y se verificó que crea la
base en la carpeta persistente:

```bash
./build/linux/x64/release/bundle/motostock_lite
```

- Ventana abierta correctamente (captura revisada manualmente).
- Base creada en `~/.local/share/com.motostock.lite/motostock.db`.
- `PRAGMA integrity_check` → `ok`.
- `PRAGMA user_version` → `1`.
- Tablas presentes: `categorias`, `productos`, `movimientos`, `configuracion`.

## Windows

La carpeta `desktop/windows/` está configurada (nombre de proyecto
`motostock_lite`, título `MotoStock Lite`, recursos de versión).

El flujo `.github/workflows/windows-release.yml` ejecuta en `windows-latest`:

```powershell
flutter pub get
flutter analyze
flutter test
flutter build windows --release
```

y publica el zip de la carpeta `Release` en la release `windows-latest`, que se
instala en Windows con un solo comando (ver
[docs/instalacion_uso.md](instalacion_uso.md)).

> En el entorno Linux de entrega no se ejecutó la compilación local de Windows
> ni se ha lanzado todavía el flujo en GitHub; no se declara verificado hasta
> ejecutarlo y probar el `.exe` en un equipo Windows.

## Pendiente / limitaciones conocidas

- Verificar `flutter build windows --release` en un equipo Windows.
- La restauración es manual (documentada); no hay botón de restauración dentro
  de la app para evitar reemplazar la base en caliente.
