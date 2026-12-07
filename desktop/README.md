# Escritorio MotoStock (Flutter)

Esqueleto de fase 0 para Linux y Windows. En fases posteriores se implementan auth,
catálogo, inventario, POS y el diario de confirmación.

## Requisitos

- Flutter 3.50.2 estable (Dart 3.14.2)
- Linux: clang, cmake, ninja, pkg-config y gtk3-devel (no presentes en el equipo de
  diagnóstico; `flutter build linux` queda pendiente hasta instalarlos con autorización)
- Windows: Visual Studio 2022 con carga "Desktop development with C++"

## Comandos

```bash
flutter pub get
flutter analyze
flutter test
flutter build linux --debug
flutter run -d linux
```
