@echo off
setlocal
title AstraTV - Indian IPTV Channels Fetcher
cd /d "%~dp0"

echo ============================================================
echo    AstraTV - Indian IPTV Auto-Scraper and Playlist Generator
echo ============================================================
echo.

where python >nul 2>nul
if %errorlevel% neq 0 (
    echo [ERROR] Python was not found in your system PATH.
    echo Please install Python 3.9+ from https://python.org/
    pause
    exit /b 1
)

python fetch_indian_channels.py %*

if %errorlevel% neq 0 (
    echo.
    echo [!] Process exited with code %errorlevel%.
    pause
) else (
    echo.
    echo [✓] Done! All Indian playlists updated successfully.
    timeout /t 5 >nul
)
