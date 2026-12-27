@echo off
setlocal
cd /d "%~dp0"
where javac >nul 2>&1 || (echo ERROR: JDK 17 or later must be installed and javac must be on PATH. & exit /b 1)
if not exist out mkdir out
javac --release 17 -encoding UTF-8 -d out src\Main.java src\Xlsx.java src\Tests.java
if errorlevel 1 exit /b 1
echo Build successful.
