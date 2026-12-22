@echo off
setlocal
cd /d "%~dp0"

if not exist "%JAVA_HOME%\bin\java.exe" (
    if exist "%USERPROFILE%\.jdks\ms-21.0.7\bin\java.exe" (
        set "JAVA_HOME=%USERPROFILE%\.jdks\ms-21.0.7"
    )
)

if "%TIZEN_FFMPEG_PATH%"=="" (
    if exist "%LOCALAPPDATA%\Microsoft\WinGet\Links\ffmpeg.exe" (
        set "TIZEN_FFMPEG_PATH=%LOCALAPPDATA%\Microsoft\WinGet\Links\ffmpeg.exe"
    )
)

if "%1"=="--no-build" (
    shift
    goto :run
)

echo Ensuring tizenServer distribution is up to date...
call gradlew.bat :tizenServer:installDist
if errorlevel 1 (
    echo Build failed!
    exit /b %ERRORLEVEL%
)

:run
call "tizenServer\build\install\tizenServer\bin\tizenServer.bat" %*
