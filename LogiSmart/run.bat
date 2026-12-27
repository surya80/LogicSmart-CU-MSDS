@echo off
setlocal
cd /d "%~dp0"
call build.bat
if errorlevel 1 exit /b 1
if not defined PORT set PORT=8080
echo Open http://localhost:%PORT% in a browser. Ctrl+C stops the server.
java -cp out Main serve data
exit /b %errorlevel%
