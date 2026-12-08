# Escritorio MotoStock (Flutter)

Aplicación de escritorio Linux/Windows: online, con autoridad comercial exclusiva
frente al móvil. Incluye login, POS con lector remoto, catálogo, inventario,
ventas/devoluciones, reportes, actividades, PDFs/Excel y control de dispositivos.

## Requisitos

- Flutter 3.50.2 estable (Dart 3.14.2)
- Linux: clang, cmake, ninja, pkg-config y gtk3-devel
- Windows: Visual Studio 2022 con carga "Desktop development with C++"

## Comandos

```bash
flutter pub get
flutter analyze
flutter test
flutter build linux --debug
flutter run -d linux
```

`make desktop-e2e` ejecuta el cliente contra la API real sobre la base `_test`
(requiere `db-test-up` y las variables `TEST_*` de `.env`).

## Vinculación con el móvil

En «Control» se genera un token de un solo uso (5 minutos) que se dibuja como QR
con `qr_flutter 4.1.0`; también se muestra en texto para copiarlo. El móvil lo
escanea desde «Más → Vincular con PC (QR)» o lo escribe a mano. El vínculo se
puede revocar desde la PC con motivo; el lector remoto deja de funcionar de
inmediato.

Los tokens de sesión se guardan en `~/.local/share/motostock/sesion.json` con
permisos `600` en Linux/macOS. En Windows quedan bajo el perfil del usuario, sin
cifrado adicional (pendiente F9-10).
