#!/usr/bin/env bash
# Listar interfaces de red para multicast. Se ejecuta desde la raíz del proyecto (usa config/ y lib/).
cd "$(dirname "$0")/.."
[ -d build/classes ] || bash scripts/compilar.sh
exec java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "build/classes:lib/*" ListarInterfaces "$@"
