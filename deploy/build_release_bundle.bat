@echo off
setlocal EnableExtensions

:: ============================================================
::     AROGYAPOS RELEASE BUNDLE BUILDER (WINDOWS)
::
::  Options:
::    --with-runtime    Bundle Java JRE + PostgreSQL for offline install
::    (default)         Lean bundle - installer downloads if needed
:: ============================================================

set "ROOT_DIR=%~dp0.."
for %%I in ("%ROOT_DIR%") do set "ROOT_DIR=%%~fI"
set "SEED_RESOURCE_ROOT=%ROOT_DIR%\src\main\resources"
set "SEED_HSN=%SEED_RESOURCE_ROOT%\data\hsn.json"
set "SEED_MEDICINE=%SEED_RESOURCE_ROOT%\data\medicine_master_seed.csv"

set "BUNDLE_RUNTIME=0"
if "%~1"=="--with-runtime" set "BUNDLE_RUNTIME=1"

set "APP_JAR_SRC="
if exist "%ROOT_DIR%\ArogyaPOS.jar" set "APP_JAR_SRC=%ROOT_DIR%\ArogyaPOS.jar"
if not defined APP_JAR_SRC if exist "%ROOT_DIR%\target\pos-1.0-SNAPSHOT.jar" set "APP_JAR_SRC=%ROOT_DIR%\target\pos-1.0-SNAPSHOT.jar"

if not defined APP_JAR_SRC (
    echo [ERROR] No built application JAR found.
    echo Expected:
    echo   %ROOT_DIR%\ArogyaPOS.jar
    echo   %ROOT_DIR%\target\pos-1.0-SNAPSHOT.jar
    echo.
    echo Run: mvn clean package -DskipTests
    exit /b 1
)

if not exist "%SEED_HSN%" (
    echo [ERROR] Required offline seed resource missing: %SEED_HSN%
    exit /b 1
)
if not exist "%SEED_MEDICINE%" (
    echo [ERROR] Required offline seed resource missing: %SEED_MEDICINE%
    exit /b 1
)
where jar >nul 2>&1
if errorlevel 1 (
    echo [ERROR] 'jar' command not found. Install a JDK before building the release bundle.
    exit /b 1
)

for /f %%I in ('powershell -NoProfile -Command "Get-Date -Format yyyyMMdd-HHmmss"') do set "STAMP=%%I"
set "DIST_ROOT=%ROOT_DIR%\dist"

if "%BUNDLE_RUNTIME%"=="1" (
    set "DIST_DIR=%DIST_ROOT%\ArogyaPOS-FullBundle-%STAMP%"
    set "ZIP_PATH=%DIST_ROOT%\ArogyaPOS-FullBundle-%STAMP%.zip"
) else (
    set "DIST_DIR=%DIST_ROOT%\ArogyaPOS-Release-%STAMP%"
    set "ZIP_PATH=%DIST_ROOT%\ArogyaPOS-Release-%STAMP%.zip"
)

if not exist "%DIST_ROOT%" mkdir "%DIST_ROOT%"
mkdir "%DIST_DIR%"
mkdir "%DIST_DIR%\docs"
mkdir "%DIST_DIR%\assets"

:: ---- Core app files ----
copy /Y "%APP_JAR_SRC%" "%DIST_DIR%\ArogyaPOS.jar" >nul
jar uf "%DIST_DIR%\ArogyaPOS.jar" -C "%SEED_RESOURCE_ROOT%" data
if errorlevel 1 (
    echo [ERROR] Failed to inject offline master data into ArogyaPOS.jar
    exit /b 1
)
jar tf "%DIST_DIR%\ArogyaPOS.jar" | findstr /x /c:"data/hsn.json" >nul
if errorlevel 1 (
    echo [ERROR] Packaged JAR is missing data/hsn.json
    exit /b 1
)
jar tf "%DIST_DIR%\ArogyaPOS.jar" | findstr /x /c:"data/medicine_master_seed.csv" >nul
if errorlevel 1 (
    echo [ERROR] Packaged JAR is missing data/medicine_master_seed.csv
    exit /b 1
)

:: Strip developer-only classes
powershell -NoProfile -Command ^
  "Add-Type -AssemblyName System.IO.Compression.FileSystem; " ^
  "$jar='%DIST_DIR%\ArogyaPOS.jar'; " ^
  "$entries=@('com/saitech/pos/util/LicenseGeneratorUtil.class','com/saitech/pos/util/AdminRecoveryUtil.class','com/saitech/pos/util/LicenseRecoveryUtil.class','com/saitech/pos/util/SupportTenantResolver.class','com/saitech/pos/util/SupportTenantResolver$TenantOption.class','com/saitech/pos/util/tools/AdminResetTool.class','com/saitech/pos/util/tools/LicenseRecoveryTool.class'); " ^
  "$zip=[System.IO.Compression.ZipFile]::Open($jar,'Update'); " ^
  "foreach($entryName in $entries){ $entry=$zip.GetEntry($entryName); if($entry){ $entry.Delete() } }; " ^
  "$zip.Dispose()"

copy /Y "%ROOT_DIR%\start.bat" "%DIST_DIR%\start.bat" >nul
copy /Y "%ROOT_DIR%\start.sh" "%DIST_DIR%\start.sh" >nul
copy /Y "%ROOT_DIR%\deploy\install_client.bat" "%DIST_DIR%\install_client.bat" >nul
copy /Y "%ROOT_DIR%\deploy\install_client.sh" "%DIST_DIR%\install_client.sh" >nul
if exist "%ROOT_DIR%\deploy\install_client.command" copy /Y "%ROOT_DIR%\deploy\install_client.command" "%DIST_DIR%\install_client.command" >nul
copy /Y "%ROOT_DIR%\deploy\update_arogya.bat" "%DIST_DIR%\update_arogya.bat" >nul
copy /Y "%ROOT_DIR%\deploy\update_arogya.sh" "%DIST_DIR%\update_arogya.sh" >nul
if exist "%ROOT_DIR%\deploy\update_arogya.command" copy /Y "%ROOT_DIR%\deploy\update_arogya.command" "%DIST_DIR%\update_arogya.command" >nul
copy /Y "%ROOT_DIR%\deploy\config.template.properties" "%DIST_DIR%\config.template.properties" >nul
copy /Y "%ROOT_DIR%\README.md" "%DIST_DIR%\README.md" >nul
copy /Y "%ROOT_DIR%\docs\PHARMACY_CLIENT_USER_GUIDE.md" "%DIST_DIR%\docs\PHARMACY_CLIENT_USER_GUIDE.md" >nul
if exist "%ROOT_DIR%\assets\arogyapos_icon.png" copy /Y "%ROOT_DIR%\assets\arogyapos_icon.png" "%DIST_DIR%\assets\arogyapos_icon.png" >nul

:: ---- Bundle runtimes if requested ----
if "%BUNDLE_RUNTIME%"=="1" (
    echo.
    echo Bundling runtimes for offline installation...
    mkdir "%DIST_DIR%\runtime"

    set "RUNTIME_SRC=%ROOT_DIR%\deploy\runtime"

    if exist "%ROOT_DIR%\deploy\runtime\java" (
        echo   Copying bundled Java from deploy\runtime\java\...
        xcopy /E /I /Y /Q "%ROOT_DIR%\deploy\runtime\java" "%DIST_DIR%\runtime\java" >nul
    ) else if exist "%ROOT_DIR%\deploy\runtime\jre.zip" (
        echo   Copying bundled Java archive...
        copy /Y "%ROOT_DIR%\deploy\runtime\jre.zip" "%DIST_DIR%\runtime\jre.zip" >nul
    ) else (
        echo   Downloading Windows Java 17 JRE ^(Adoptium Temurin^)...
        powershell -NoProfile -Command "[Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12; Invoke-WebRequest -Uri 'https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jre/hotspot/normal/eclipse' -OutFile '%DIST_DIR%\runtime\jre.zip'"
        if exist "%DIST_DIR%\runtime\jre.zip" (
            echo   Java JRE downloaded.
        ) else (
            echo   [WARNING] Failed to download Java JRE. Client will need Java installed.
        )
    )

    if exist "%ROOT_DIR%\deploy\runtime\pgsql" (
        echo   Copying bundled PostgreSQL from deploy\runtime\pgsql\...
        xcopy /E /I /Y /Q "%ROOT_DIR%\deploy\runtime\pgsql" "%DIST_DIR%\runtime\pgsql" >nul
    ) else if exist "%ROOT_DIR%\deploy\runtime\pgsql.zip" (
        echo   Copying bundled PostgreSQL archive...
        copy /Y "%ROOT_DIR%\deploy\runtime\pgsql.zip" "%DIST_DIR%\runtime\pgsql.zip" >nul
    ) else (
        echo   NOTE: PostgreSQL binaries must be placed manually.
        echo   Download from: https://www.enterprisedb.com/download-postgresql-binaries
        echo   Place as: deploy\runtime\pgsql.zip or extract to deploy\runtime\pgsql\
    )

    echo   Runtime bundling complete.
)

:: ---- Create zip ----
powershell -NoProfile -Command "Compress-Archive -Path '%DIST_DIR%\*' -DestinationPath '%ZIP_PATH%' -Force"

echo.
echo ============================================
echo Release bundle created:
echo   Folder: %DIST_DIR%
echo   Zip   : %ZIP_PATH%
if "%BUNDLE_RUNTIME%"=="1" (
    echo   Type  : FULL BUNDLE ^(includes runtimes^)
) else (
    echo   Type  : LEAN ^(installer downloads runtimes if needed^)
)
echo.
echo Next steps:
echo   1. Send the zip to the client or deployment engineer
echo   2. Client runs install_client.bat ^(Windows^) or install_client.command ^(macOS^)
echo   3. Everything else is automatic
echo ============================================
pause
