@echo off
setlocal
cd /d "%~dp0" || exit /b 1
if not exist D:\ exit /b 1
set "MAVEN_USER_HOME=D:\MavenRepository"
set "MAVEN_OPTS=%MAVEN_OPTS% -Dmaven.repo.local=D:/MavenRepository/repository"
set "TEMP=D:\MavenRepository\tmp"
set "TMP=%TEMP%"
if not exist "%TEMP%" mkdir "%TEMP%"
call mvnw.cmd %*
exit /b %errorlevel%
