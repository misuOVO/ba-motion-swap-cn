@echo off
chcp 65001 >nul
title Blue Archive Model Viewer - local mirror
cd /d "%~dp0"

echo ============================================================
echo   Blue Archive Model Viewer  ^(local mirror^)
echo ============================================================
echo.
echo   Starting local server on http://127.0.0.1:8848/
echo   Models are fetched once through a GitHub mirror, then cached
echo   in .\models so later loads are instant and offline.
echo.
echo   Close this window to stop the server.
echo ============================================================
echo.

start "" http://127.0.0.1:8848/

python "%~dp0server.py" 8848
if errorlevel 1 (
  echo.
  echo [!] Python not found or the server crashed.
  pause
)
