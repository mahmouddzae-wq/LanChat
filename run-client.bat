@echo off
REM LanChat GUI Client launcher for Windows
set SCRIPT_DIR=%~dp0
set JAR=%SCRIPT_DIR%build\libs\LanChat-1.0.0.jar

if exist "%JAR%" (
    java -jar "%JAR%" %*
) else (
    echo JAR not found. Run: gradlew.bat build
    exit /b 1
)
