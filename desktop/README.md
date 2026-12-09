# MotoStock Lite — cliente de escritorio

Aplicación Flutter para Linux/Windows con SQLite local. No usa backend, red,
login, sincronización ni servicios externos.

## Comandos

```bash
flutter pub get
flutter analyze
flutter test
flutter run -d linux
flutter build linux --release
```

En Windows: `flutter run -d windows` y `flutter build windows --release`.

## Estructura

- `lib/datos/`: esquema SQLite, migraciones y repositorio transaccional.
- `lib/estado/`: estado global mínimo (configuración y avisos).
- `lib/screens/`: Inicio, Productos, Categorías, Inventario, Movimientos y
  Configuración.
- `lib/widgets/`: componentes visuales reutilizados del proyecto original.
- `lib/modelos.dart`: modelos y conversión de importes en céntimos.
- `test/`: pruebas reales de SQLite, validaciones y widgets.

## Datos y respaldo

La base se guarda en la carpeta persistente de datos de la aplicación. La ruta
exacta se muestra en **Configuración → Datos locales**. El respaldo usa
`VACUUM INTO` y verifica la integridad con `PRAGMA integrity_check`.

Consulta `../docs/respaldo_restauracion.md`.
