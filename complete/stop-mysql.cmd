@echo off
cd /d "%~dp0" || exit /b 1
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File ".\windows\mysql.ps1" -Action Stop
if errorlevel 1 pause
