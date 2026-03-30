@echo off
setlocal EnableExtensions

set "ROOT_DIR=%~dp0.."
for %%I in ("%ROOT_DIR%") do set "ROOT_DIR=%%~fI"
set "SEED_RESOURCE_ROOT=%ROOT_DIR%\src\main\resources"
set "SEED_HSN=%SEED_RESOURCE_ROOT%\data\hsn.json"
set "SEED_MEDICINE=%SEED_RESOURCE_ROOT%\data\medicine_master_seed.csv"

set "APP_JAR_SRC="
if exist "%ROOT_DIR%\ArogyaPOS.jar" set "APP_JAR_SRC=%ROOT_DIR%\ArogyaPOS.jar"
if not defined APP_JAR_SRC if exist "%ROOT_DIR%\target\pos-1.0-SNAPSHOT.jar" set "APP_JAR_SRC=%ROOT_DIR%\target\pos-1.0-SNAPSHOT.jar"

if not defined APP_JAR_SRC (
    echo [ERROR] No built application JAR found.
    echo Expected:
    echo   %ROOT_DIR%\ArogyaPOS.jar
    echo   %ROOT_DIR%\target\pos-1.0-SNAPSHOT.jar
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
set "DIST_DIR=%DIST_ROOT%\ArogyaPOS-Release-%STAMP%"
set "ZIP_PATH=%DIST_ROOT%\ArogyaPOS-Release-%STAMP%.zip"

if not exist "%DIST_ROOT%" mkdir "%DIST_ROOT%"
mkdir "%DIST_DIR%"
mkdir "%DIST_DIR%\docs"
mkdir "%DIST_DIR%\assets"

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
copy /Y "%ROOT_DIR%\deploy\install_client.command" "%DIST_DIR%\install_client.command" >nul
copy /Y "%ROOT_DIR%\deploy\update_arogya.bat" "%DIST_DIR%\update_arogya.bat" >nul
copy /Y "%ROOT_DIR%\deploy\update_arogya.sh" "%DIST_DIR%\update_arogya.sh" >nul
copy /Y "%ROOT_DIR%\deploy\update_arogya.command" "%DIST_DIR%\update_arogya.command" >nul
copy /Y "%ROOT_DIR%\deploy\config.template.properties" "%DIST_DIR%\config.template.properties" >nul
copy /Y "%ROOT_DIR%\README.md" "%DIST_DIR%\README.md" >nul
copy /Y "%ROOT_DIR%\docs\README.md" "%DIST_DIR%\docs\README.md" >nul
copy /Y "%ROOT_DIR%\docs\PHARMACY_CLIENT_USER_GUIDE.md" "%DIST_DIR%\docs\PHARMACY_CLIENT_USER_GUIDE.md" >nul
copy /Y "%ROOT_DIR%\docs\AROGYA_POS_PITCH_DECK.md" "%DIST_DIR%\docs\AROGYA_POS_PITCH_DECK.md" >nul
copy /Y "%ROOT_DIR%\docs\DEPLOYMENT_ENGINEER_GUIDE.md" "%DIST_DIR%\docs\DEPLOYMENT_ENGINEER_GUIDE.md" >nul
copy /Y "%ROOT_DIR%\docs\CLIENT_TROUBLESHOOTING_AND_RESOLUTION_GUIDE.md" "%DIST_DIR%\docs\CLIENT_TROUBLESHOOTING_AND_RESOLUTION_GUIDE.md" >nul
copy /Y "%ROOT_DIR%\deploy\README_UPDATER.md" "%DIST_DIR%\docs\README_UPDATER.md" >nul
copy /Y "%ROOT_DIR%\deploy\README_BACKUP_GUIDE.md" "%DIST_DIR%\docs\README_BACKUP_GUIDE.md" >nul
copy /Y "%ROOT_DIR%\assets\arogyapos_icon.png" "%DIST_DIR%\assets\arogyapos_icon.png" >nul

powershell -NoProfile -Command "Compress-Archive -Path '%DIST_DIR%\*' -DestinationPath '%ZIP_PATH%' -Force"

echo Release bundle created:
echo   Folder: %DIST_DIR%
echo   Zip   : %ZIP_PATH%
echo.
echo Next steps:
echo - Send the zip to the deployment engineer or client.
echo - Client runs install_client.bat on Windows or install_client.command on macOS.
echo - On first launch for a new site, ArogyaPOS will preload offline medicine and HSN masters into the local database.
pause
