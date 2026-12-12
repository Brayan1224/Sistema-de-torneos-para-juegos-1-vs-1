@echo off
rem Regenera config\keystore.jks (servidor) y config\truststore.jks (clientes).
rem Uso: scripts\generar_certificados.bat [IP_del_servidor]
cd /d "%~dp0..\config"
set PASS=123456
set SAN=dns:localhost,ip:127.0.0.1
if not "%~1"=="" set SAN=%SAN%,ip:%~1
del /q keystore.jks truststore.jks servidor.crt 2>nul
keytool -genkeypair -alias servidor -keyalg RSA -keysize 3072 -sigalg SHA256withRSA -validity 730 -dname "CN=localhost, OU=Prueba, O=SistemaDeTorneos, C=MX" -ext "SAN=%SAN%" -storetype JKS -keystore keystore.jks -storepass %PASS% -keypass %PASS%
keytool -exportcert -alias servidor -keystore keystore.jks -storepass %PASS% -rfc -file servidor.crt
keytool -importcert -noprompt -alias servidor -file servidor.crt -storetype JKS -keystore truststore.jks -storepass %PASS%
echo Listo. SAN = %SAN%
