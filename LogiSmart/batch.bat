@echo off
setlocal
cd /d "%~dp0"
call build.bat
if errorlevel 1 exit /b 1
set DAYS=%~1
if not defined DAYS set DAYS=30
set SPEED=%~2
if not defined SPEED set SPEED=35
java -cp out Main batch data %DAYS% %SPEED% results
exit /b %errorlevel%
