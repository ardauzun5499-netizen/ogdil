@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0paket-hazirla.ps1"
if not errorlevel 1 start "" "%~dp0hazir"
pause
