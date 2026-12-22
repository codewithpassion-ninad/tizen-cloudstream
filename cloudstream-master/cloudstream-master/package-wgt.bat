@echo off
setlocal
cd /d "%~dp0"

echo [1/3] Building tizen-app/dist for Chromium M69...
call npm --prefix "%~dp0tizen-app" run build
if errorlevel 1 (
    echo Build failed with exit code %ERRORLEVEL%.
    exit /b %ERRORLEVEL%
)

set "TIZEN_CLI=C:\tizen-studio\tools\ide\bin\tizen.bat"
if not exist "%TIZEN_CLI%" (
    echo Tizen CLI not found at %TIZEN_CLI%
    exit /b 1
)

echo [2/3] Running tizen build-web on tizen-app\dist...
call "%TIZEN_CLI%" build-web -- "%~dp0tizen-app\dist"
if errorlevel 1 (
    echo tizen build-web failed with exit code %ERRORLEVEL%.
    exit /b %ERRORLEVEL%
)

set "PKG_SOURCE=%~dp0tizen-app\dist\.buildResult"
if not exist "%PKG_SOURCE%" (
    set "PKG_SOURCE=%~dp0tizen-app\dist"
)

echo [3/3] Packaging .wgt from %PKG_SOURCE%...
call "%TIZEN_CLI%" package -t wgt -o "%~dp0tizen-app" -- "%PKG_SOURCE%"
if errorlevel 1 (
    echo tizen package failed with exit code %ERRORLEVEL%.
    exit /b %ERRORLEVEL%
)

echo Done! Check tizen-app\ for the generated .wgt file.
exit /b 0
