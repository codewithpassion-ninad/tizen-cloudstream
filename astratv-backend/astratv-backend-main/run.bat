@echo off
setlocal
title AstraTV - IPTV Backend and Frontend
cd /d "%~dp0"

echo ============================================================
echo    AstraTV - Starting Backend and Frontend Web Player
echo ============================================================
echo.

where node >nul 2>nul
if %errorlevel% neq 0 (
    echo [ERROR] Node.js was not found in your system PATH.
    echo Please download and install Node.js from https://nodejs.org/
    echo After installation is complete, rerun this file.
    echo.
    pause
    exit /b 1
)

node run.js %*

if %errorlevel% neq 0 (
    echo.
    echo Server process ended with code %errorlevel%.
    pause
)
