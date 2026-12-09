# ADR-Lite-001 — Arquitectura de MotoStock Lite

- **Estado:** aceptada para la rama `motostock-lite`.
- **Fecha:** 2026-12-09.
- **Base:** commit `d440277` (etiqueta local `motostock-v1-base`).

## Contexto

El cliente dispone de un presupuesto de S/ 30 y necesita un gestor de
inventario básico, estable y completamente local. El historial del proyecto Pro
no contiene una versión que sea solo inventario, pero sí un cliente Flutter de
escritorio con pantallas, modelos, tema visual y componentes reutilizables.

## Decisión

1. **Una sola aplicación Flutter de escritorio** (`desktop/`) con la estética y
   los componentes del cliente Pro.
2. **SQLite local** mediante `sqflite_common_ffi`, sin backend, sin red y sin
   servicios externos.
3. **Base de datos en la carpeta persistente del sistema**
   (`getApplicationSupportDirectory`), nunca en temporales ni junto al
   ejecutable.
4. **Migraciones versionadas** con `PRAGMA user_version` y creación incremental
   del esquema. Las claves foráneas se activan en cada apertura.
5. **WAL** para tolerancia a cierres y `VACUUM INTO` para copias consistentes,
   seguidas de `PRAGMA integrity_check`.
6. **Reglas en la base de datos y en el repositorio**:
   - stock entero no negativo;
   - importes en céntimos enteros;
   - códigos internos únicos e inmutables (generados `P000001`, …);
   - nombres de categoría únicos sin distinguir mayúsculas;
   - movimientos inmutables mediante disparadores;
   - actualización de stock y movimiento en la misma transacción;
   - trigger que impide cambiar stock sin un movimiento que lo respalde;
   - desactivación lógica de productos;
   - trigger que impide desactivar categorías con productos activos.
7. **Seis secciones**: Inicio, Productos, Categorías, Inventario, Movimientos y
   Configuración.
8. **Sin autenticación**: es una aplicación local de un solo usuario. No hay
   tokens, sesiones, permisos por dispositivo ni sincronización.

## Consecuencias

- Se eliminan del árbol Lite backend, Android, contratos, infraestructura,
  Docker, CI de backend/Android y documentación Pro obsoleta.
- La aplicación no depende de PostgreSQL, Supabase, Render, FastAPI,
  WebSockets, QR, escáner remoto ni login.
- El respaldo es manual y local. El usuario es responsable de guardar el archivo
  en un medio externo.
- El alcance excluye ventas, pagos, devoluciones comerciales, clientes, fiados,
  caja, facturación electrónica y exportaciones.

## Alternativas descartadas

- **Mantener FastAPI/PostgreSQL local:** mayor costo de instalación,
  mantenimiento y soporte; innecesario para un solo equipo.
- **Copiar el archivo `.db` abierto:** riesgo de copia inconsistente con WAL;
  se descarta por `VACUUM INTO`.
- **Microservicios, Redis o sincronización:** fuera de presupuesto y alcance.
