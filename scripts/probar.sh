#!/usr/bin/env bash
# Prueba integral (ver test/PruebaIntegral.java). Requiere PostgreSQL con el esquema cargado.
# Uso: scripts/probar.sh [perdida_udp]     p. ej. 0.3 = se pierde el 30 % de los datagramas UDP
cd "$(dirname "$0")/.."
bash scripts/compilar.sh >/dev/null || exit 1
javac -encoding UTF-8 -cp "build/classes:lib/*" -d build/classes test/PruebaIntegral.java || exit 1
LANZAR=(java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dudp.perdidaSimulada="${1:-0.3}" -cp "build/classes:lib/*" PruebaIntegral)
if [ -z "$DISPLAY" ] && command -v xvfb-run >/dev/null; then exec xvfb-run -a "${LANZAR[@]}"; else exec "${LANZAR[@]}"; fi
