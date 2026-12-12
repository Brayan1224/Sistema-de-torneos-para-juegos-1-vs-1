@echo off
rem Se ejecuta desde cualquier carpeta; usa config\ y lib\ de la raiz del proyecto.
cd /d "%~dp0.."
if not exist build\classes call scripts\compilar.bat
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "build\classes;lib\*" ListarInterfaces %*
