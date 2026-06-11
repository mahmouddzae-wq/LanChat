@echo off
REM LanChat Headless Server launcher for Windows
set SCRIPT_DIR=%~dp0
set JAR=%SCRIPT_DIR%build\libs\LanChat-1.0.0.jar
set PORT=%1
if "%PORT%"=="" set PORT=9000

if exist "%JAR%" (
    java -jar "%JAR%" --server --port %PORT%
) else (
    echo JAR not found. Run: gradlew.bat build
    exit /b 1
)
