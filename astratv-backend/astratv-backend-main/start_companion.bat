@echo off
title JioTV Go Companion for AstraTV
echo ========================================================
echo        JioTV Go Companion Service for AstraTV
echo ========================================================
echo.
echo Starting JioTV Go companion on http://localhost:5001 ...
echo.
echo First-time setup:
echo 1. Open your browser to: http://localhost:5001
echo 2. Login with your Jio mobile number via OTP.
echo.
echo AstraTV will automatically route all restricted channels
echo (Zee, Star, Sony, etc.) through this companion!
echo ========================================================
echo.
companion\jiotv_go.exe serve --host 0.0.0.0 --port 5001
pause
