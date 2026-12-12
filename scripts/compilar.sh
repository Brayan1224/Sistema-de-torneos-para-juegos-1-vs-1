#!/usr/bin/env bash
# Compila todo el código de src/ en build/classes (requiere JDK 21+)
set -e
cd "$(dirname "$0")/.."
rm -rf build/classes && mkdir -p build/classes
javac -encoding UTF-8 -cp "lib/*" -d build/classes src/*.java
echo "Compilado en build/classes"
