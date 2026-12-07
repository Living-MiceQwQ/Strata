@echo off
setlocal

cd /d "%~dp0"
set "PROJECT_DIR=%~dp0"
set "NUMEN_ROOT=%~dp0..\minecraft-numen-audit"
set "NUMEN_SERVER=%NUMEN_ROOT%\numen\fabric\runs\server"
set "STRATA_VERSION="
set "VEXBOT_VERSION="
for /f "usebackq tokens=1,* delims==" %%A in ("%PROJECT_DIR%gradle.properties") do (
    if "%%A"=="mod_version" set "STRATA_VERSION=%%B"
    if "%%A"=="vexbot_version" set "VEXBOT_VERSION=%%B"
)
if not defined STRATA_VERSION (
    echo [Strata] Missing mod_version in gradle.properties.
    pause
    exit /b 1
)
if not defined VEXBOT_VERSION (
    echo [Strata] Missing vexbot_version in gradle.properties.
    pause
    exit /b 1
)
set "STRATA_JAR=strata-%STRATA_VERSION%-dev.jar"
set "VEXBOT_JAR=vexbot-%VEXBOT_VERSION%.jar"

if not exist "%NUMEN_ROOT%\gradlew.bat" (
    echo [Strata] Missing the pinned Numen checkout at ..\minecraft-numen-audit
    pause
    exit /b 1
)

if not exist "%PROJECT_DIR%build\devlibs\%STRATA_JAR%" (
    echo [Strata] Missing build\devlibs\%STRATA_JAR%
    echo [Strata] Run .\gradlew.bat build --no-daemon first.
    pause
    exit /b 1
)

for %%F in ("%NUMEN_SERVER%\mods\vexbot-*.jar") do if exist "%%~fF" if /I not "%%~nxF"=="%VEXBOT_JAR%" (
    echo [Strata] Move %%~nxF out of the test server mods directory before loading %VEXBOT_JAR%.
    pause
    exit /b 1
)

if not exist "%NUMEN_SERVER%\mods\%VEXBOT_JAR%" if exist "%PROJECT_DIR%.artifacts\vexbot\%VEXBOT_JAR%" (
    copy /Y "%PROJECT_DIR%.artifacts\vexbot\%VEXBOT_JAR%" "%NUMEN_SERVER%\mods\%VEXBOT_JAR%" >nul
)

if not exist "%NUMEN_SERVER%\mods\%VEXBOT_JAR%" (
    echo [Strata] Install the pinned %VEXBOT_JAR% in the test server mods directory.
    pause
    exit /b 1
)

where java >nul 2>&1
if errorlevel 1 (
    echo [Strata] Java was not found on PATH. Java 21 is required.
    pause
    exit /b 1
)

set "STRATA_TARGET=%NUMEN_SERVER%\mods\strata-dev.jar"
if not exist "%STRATA_TARGET%" (
    for %%F in ("%NUMEN_SERVER%\mods\strata-*-dev.jar") do if exist "%%~fF" set "STRATA_TARGET=%%~fF"
)
copy /Y "%PROJECT_DIR%build\devlibs\%STRATA_JAR%" "%STRATA_TARGET%" >nul || exit /b 1
set "JAVA_TOOL_OPTIONS=-Dstrata.vex.tactics.enabled=true -Dstrata.vex.pvp.enabled=true"
pushd "%NUMEN_ROOT%"
echo [Strata] Starting the pinned Numen Fabric development server on 127.0.0.1:25590
echo [Strata] Strata %STRATA_VERSION% and VexBot %VEXBOT_VERSION% loaded for same-body tactics.
call gradlew.bat :numen:fabric:runServer --no-daemon --console=plain
set "EXIT_CODE=%ERRORLEVEL%"
popd

echo [Strata] Server stopped with exit code %EXIT_CODE%.
pause
exit /b %EXIT_CODE%
