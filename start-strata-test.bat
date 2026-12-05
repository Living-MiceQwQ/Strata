@echo off
setlocal

cd /d "%~dp0"
set "PROJECT_DIR=%~dp0"
set "NUMEN_ROOT=%~dp0..\minecraft-numen-audit"
set "NUMEN_SERVER=%NUMEN_ROOT%\numen\fabric\runs\server"

if not exist "%NUMEN_ROOT%\gradlew.bat" (
    echo [Strata] Missing the pinned Numen checkout at ..\minecraft-numen-audit
    pause
    exit /b 1
)

if not exist "%PROJECT_DIR%build\devlibs\strata-0.1.0-dev.jar" (
    echo [Strata] Missing build\devlibs\strata-0.1.0-dev.jar
    echo [Strata] Run .\gradlew.bat build --no-daemon first.
    pause
    exit /b 1
)

if not exist "%NUMEN_SERVER%\mods\vexbot-3.2.5+mc1.21.11.jar" (
    echo [Strata] Missing VexBot in the pinned Numen test server.
    pause
    exit /b 1
)

where java >nul 2>&1
if errorlevel 1 (
    echo [Strata] Java was not found on PATH. Java 21 is required.
    pause
    exit /b 1
)

copy /Y "%PROJECT_DIR%build\devlibs\strata-0.1.0-dev.jar" "%NUMEN_SERVER%\mods\strata-0.1.0-dev.jar" >nul
set "JAVA_TOOL_OPTIONS=-Dstrata.vex.tactics.enabled=true -Dstrata.vex.pvp.enabled=true"
pushd "%NUMEN_ROOT%"
echo [Strata] Starting the pinned Numen Fabric development server on 127.0.0.1:25590
echo [Strata] Strata dev jar copied and Vex tactical modes enabled.
call gradlew.bat :numen:fabric:runServer --no-daemon --console=plain
set "EXIT_CODE=%ERRORLEVEL%"
popd

echo [Strata] Server stopped with exit code %EXIT_CODE%.
pause
exit /b %EXIT_CODE%
