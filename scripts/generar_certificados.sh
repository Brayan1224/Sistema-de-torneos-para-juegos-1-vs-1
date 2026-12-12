#!/usr/bin/env bash
# Regenera config/keystore.jks (servidor, con clave privada DE PRUEBA) y config/truststore.jks
# (clientes, SOLO certificado público). Uso:  scripts/generar_certificados.sh [IP_o_nombre_del_servidor ...]
# Ej.: scripts/generar_certificados.sh 192.168.1.20   -> el certificado será válido para esa IP además de localhost.
set -e
cd "$(dirname "$0")/../config"
PASS=123456
SAN="dns:localhost,ip:127.0.0.1"
for h in "$@"; do
  if [[ "$h" =~ ^[0-9.]+$ ]]; then SAN="$SAN,ip:$h"; else SAN="$SAN,dns:$h"; fi
done
rm -f keystore.jks truststore.jks servidor.crt
keytool -genkeypair -alias servidor -keyalg RSA -keysize 3072 -sigalg SHA256withRSA -validity 730 \
  -dname "CN=localhost, OU=Prueba, O=SistemaDeTorneos, C=MX" -ext "SAN=$SAN" \
  -storetype JKS -keystore keystore.jks -storepass $PASS -keypass $PASS
keytool -exportcert -alias servidor -keystore keystore.jks -storepass $PASS -rfc -file servidor.crt
keytool -importcert -noprompt -alias servidor -file servidor.crt -storetype JKS -keystore truststore.jks -storepass $PASS
echo "Listo. SAN = $SAN"
echo "Copia SOLO truststore.jks (y red.properties) a las computadoras de los clientes."
