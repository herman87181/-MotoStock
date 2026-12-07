#!/usr/bin/env bash
# Diagnóstico de solo lectura. No instala nada ni accede a datos privados.
set -u

seccion() {
  printf '\n== %s ==\n' "$1"
}

seccion "Sistema"
cat /etc/os-release 2>/dev/null | sed -n '1,5p'
uname -srm

seccion "Herramientas"
FLUTTER_BIN="${FLUTTER:-$(command -v flutter 2>/dev/null || echo "${HOME}/.local/share/flutter/bin/flutter")}"
for herramienta in git docker java javac adb psql pg_dump python3 uv gradle clang cmake ninja pkg-config; do
  if command -v "${herramienta}" >/dev/null 2>&1; then
    printf '%-12s %s\n' "${herramienta}" "$(command -v "${herramienta}")"
  else
    printf '%-12s AUSENTE\n' "${herramienta}"
  fi
done
if [ -x "${FLUTTER_BIN}" ] || command -v "${FLUTTER_BIN}" >/dev/null 2>&1; then
  printf '%-12s %s\n' flutter "${FLUTTER_BIN}"
  printf '%-12s %s\n' dart "$(dirname "${FLUTTER_BIN}")/dart"
else
  printf '%-12s AUSENTE\n' flutter
  printf '%-12s AUSENTE\n' dart
fi

seccion "Versiones"
git --version 2>&1
docker --version 2>&1
docker compose version 2>&1
java -version 2>&1 | head -1
adb version 2>&1 | head -1
psql --version 2>&1
pg_dump --version 2>&1
python3 --version 2>&1
uv --version 2>&1
"${FLUTTER_BIN}" --version 2>&1 | head -4
gradle --version 2>&1 | grep -E '^Gradle' | head -1
cmake --version 2>&1 | head -1
ninja --version 2>&1
pkg-config --modversion gtk+-3.0 2>&1

seccion "Android SDK"
printf 'ANDROID_HOME=%s\n' "${ANDROID_HOME:-}"
printf 'ANDROID_SDK_ROOT=%s\n' "${ANDROID_SDK_ROOT:-}"
ls "${HOME}/Android/Sdk/platforms" 2>/dev/null || true
ls "${HOME}/Android/Sdk/build-tools" 2>/dev/null || true

seccion "Docker"
docker info --format 'Servidor Docker {{.ServerVersion}}' 2>&1
docker ps --format '{{.Names}}' 2>&1 | head -10

seccion "Puertos"
ss -ltn 2>/dev/null | grep -E ':(5432|5433|8000)\b' || echo "5432/5433/8000 libres"
