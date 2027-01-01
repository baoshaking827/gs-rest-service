@echo off
setlocal
cd /d "%~dp0" || exit /b 1
echo Open http://127.0.0.1:18087/ after startup. Press Ctrl+C to stop.
call mvn-d.cmd spring-boot:run "-Dspring-boot.run.profiles=local" "-Dspring-boot.run.arguments=--server.port=18087 --server.address=127.0.0.1"
if errorlevel 1 pause
