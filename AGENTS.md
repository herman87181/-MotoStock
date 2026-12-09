# AGENTS.md — MotoStock Lite

## Misión

Mantener MotoStock Lite como un gestor de inventario local, simple, estable y
sin sobreingeniería. La rama `motostock-lite` es independiente de MotoStock Pro
y no debe fusionarse con `master`.

## Reglas no negociables

- Flutter de escritorio (Linux/Windows) + SQLite local. Sin backend, red,
  PostgreSQL, Supabase, Render, WebSockets, QR, sincronización ni login.
- La base se guarda en la carpeta persistente de datos de la aplicación.
- Stock entero no negativo; importes en céntimos enteros; sin `double` para
  dinero.
- El stock solo cambia mediante movimientos inmutables, en la misma transacción.
- Códigos internos únicos e inmutables; categorías sin nombres duplicados.
- Productos se desactivan lógicamente. No se desactiva una categoría con
  productos activos.
- Respaldos con `VACUUM INTO` + `PRAGMA integrity_check`; nunca copiar el
  archivo abierto a mano.
- No agregar ventas, pagos, devoluciones comerciales, clientes, fiados, caja,
  facturación electrónica, etiquetas PDF, Excel ni control entre dispositivos.
- No inventar resultados de pruebas. Registrar comandos y resultados reales.

## Flujo de trabajo

```bash
cd desktop
flutter pub get
flutter analyze
flutter test
flutter build linux --release
```

La compilación de Windows está preparada en `desktop/windows/`, pero debe
verificarse en un equipo Windows antes de declararla probada.

## Documentación

- `README.md`
- `docs/instalacion_uso.md`
- `docs/respaldo_restauracion.md`
- `docs/pruebas.md`
- `docs/decisiones/ADR-Lite-001-arquitectura.md`
