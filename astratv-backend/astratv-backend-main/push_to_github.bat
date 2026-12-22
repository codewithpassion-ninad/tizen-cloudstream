@echo off
title AstraTV - Push to GitHub
cd /d "%~dp0"
echo ======================================================
echo    AstraTV - Automated GitHub Deployment
echo ======================================================
echo.

node push_to_github.js

echo.
pause
