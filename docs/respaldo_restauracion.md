# Respaldo y restauración — MotoStock Lite

## Crear una copia

1. Abre **Configuración → Copia de seguridad**.
2. Pulsa **Guardar copia de seguridad…**.
3. Elige la carpeta y el nombre del archivo (por defecto
   `respaldo-motostock-AAAAMMDD-HHmm.db`).
4. La aplicación crea la copia con `VACUUM INTO`, ejecuta
   `PRAGMA integrity_check` y solo entonces deja el archivo en la ubicación
   elegida.

`VACUUM INTO` produce una instantánea consistente de la base abierta, incluido
el contenido confirmado del journal WAL. No se debe copiar a mano el archivo
`motostock.db` mientras la aplicación está abierta.

La copia no incluye ningún dato externo: es un único archivo SQLite
autocontenido.

## Restaurar una copia

> La restauración reemplaza todos los datos actuales. Haz una copia de la base
> actual antes de restaurar si necesitas conservarla.

1. Cierra MotoStock Lite por completo.
2. Localiza la carpeta de datos. La ruta exacta se muestra en
   **Configuración → Datos locales**; habitualmente:
   - Linux: `~/.local/share/com.motostock.lite/`
   - Windows: `%APPDATA%\com.motostock\motostock_lite\`
3. Si existen, elimina `motostock.db-wal` y `motostock.db-shm`.
4. Renombra la base actual, por ejemplo `motostock.db.antes`, como respaldo.
5. Copia el archivo de respaldo a la carpeta y renómbralo a `motostock.db`.
6. Abre MotoStock Lite. Verifica el resumen, algunos productos y el kardex.

Al abrir, la aplicación vuelve a activar claves foráneas y modo WAL.

## Verificación manual de una copia

Con SQLite instalado:

```bash
sqlite3 respaldo-motostock-AAAAMMDD-HHmm.db "PRAGMA integrity_check;"
sqlite3 respaldo-motostock-AAAAMMDD-HHmm.db "SELECT COUNT(*) FROM productos;"
sqlite3 respaldo-motostock-AAAAMMDD-HHmm.db "SELECT COUNT(*) FROM movimientos;"
```

`PRAGMA integrity_check` debe devolver `ok`.

## Buenas prácticas

- Guarda la copia fuera del equipo (USB, disco externo) y en una carpeta
  distinta a la de datos.
- Haz copias antes de cambios grandes o de restaurar.
- Conserva más de una copia reciente.
- No edites la base con herramientas externas mientras la aplicación está
  abierta.
- No hay respaldo automático en la nube ni servicios externos: la
  responsabilidad del archivo es local.
