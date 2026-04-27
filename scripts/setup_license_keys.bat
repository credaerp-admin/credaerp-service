@echo off
REM ArogyaPOS License Key Generator - Windows
REM Generates RSA key pair for license signing

setlocal enabledelayedexpansion

echo ==========================================
echo   ArogyaPOS - License Key Generator
echo ==========================================
echo.

REM Check Maven
where mvn >nul 2>nul
if errorlevel 1 (
    echo [X] ERROR: Maven not found. Install Maven or add to PATH
    exit /b 1
)

REM Check Java
where java >nul 2>nul
if errorlevel 1 (
    echo [X] ERROR: Java not found. Install Java 17+
    exit /b 1
)

REM Get project root
cd /d "%~dp0\.."
set PROJECT_ROOT=%CD%

REM Build if needed
if not exist "%PROJECT_ROOT%\target\test-classes" (
    echo [*] Building project...
    call mvn clean compile test-compile -q
    if errorlevel 1 (
        echo [X] Build failed
        exit /b 1
    )
    echo [OK] Build complete
    echo.
)

REM Generate keys
echo [*] Generating RSA 2048-bit key pair...
echo.
cd /d "%PROJECT_ROOT%"
java -cp target\test-classes;target\classes com.saitech.pos.util.LicenseKeyGeneratorTool

echo [OK] Key generation complete!
echo.
echo Usage:
echo   set AROGYAPOS_LICENSE_PRIVATE_KEY=^<paste-private-key-above^>
echo   java -cp target\test-classes;target\classes com.saitech.pos.util.LicenseGeneratorUtil
echo.
echo For detailed guide, see: PRODUCTION_DEPLOYMENT_GUIDE.md
echo.

