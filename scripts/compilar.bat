@echo off
rem Compila todo src\ en build\classes (requiere JDK 21+)
cd /d "%~dp0.."
if exist build\classes rmdir /s /q build\classes
mkdir build\classes
dir /s /b src\*.java > build\fuentes.txt
javac -encoding UTF-8 -cp "lib\*" -d build\classes @build\fuentes.txt
if errorlevel 1 exit /b 1
echo Compilado en build\classes
