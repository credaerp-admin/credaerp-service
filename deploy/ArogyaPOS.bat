@echo off
setlocal EnableExtensions EnableDelayedExpansion

set "SCRIPT_DIR=%~dp0"
for %%I in ("%SCRIPT_DIR%.") do set "SCRIPT_DIR=%%~fI"
set "INSTALL_DIR=%USERPROFILE%\ArogyaPOS"
set "DESKTOP_DIR=%USERPROFILE%\Desktop"
set "APP_JAR_NAME=ArogyaPOS.jar"
set "CONFIG_TEMPLATE_NAME=config.template.properties"
set "UPDATE_FILE_NAME=medicines_update.csv"
set "PG_PORT=5432"

if not exist "%INSTALL_DIR%" mkdir "%INSTALL_DIR%"
if not exist "%INSTALL_DIR%\backups" mkdir "%INSTALL_DIR%\backups"
if not exist "%INSTALL_DIR%\docs" mkdir "%INSTALL_DIR%\docs"
if not exist "%INSTALL_DIR%\updates" mkdir "%INSTALL_DIR%\updates"

call :syncBundleIntoInstall
call :createDesktopShortcut
call :ensureDatabase
call :launchApp
exit /b 0

:syncBundleIntoInstall
call :resolveBundleJar
if defined BUNDLE_JAR (
    if exist "%INSTALL_DIR%\%APP_JAR_NAME%" (
        fc /b "%BUNDLE_JAR%" "%INSTALL_DIR%\%APP_JAR_NAME%" >nul 2>&1
        if errorlevel 1 (
            taskkill /F /IM "javaw.exe" /FI "WINDOWTITLE eq *ArogyaPOS*" >nul 2>&1
            for /f %%I in ('powershell -NoProfile -Command "Get-Date -Format yyyyMMdd-HHmmss"') do set "STAMP=%%I"
            copy /Y "%INSTALL_DIR%\%APP_JAR_NAME%" "%INSTALL_DIR%\backups\ArogyaPOS-!STAMP!.jar" >nul
        )
    )
    if /I not "%BUNDLE_JAR%"=="%INSTALL_DIR%\%APP_JAR_NAME%" copy /Y "%BUNDLE_JAR%" "%INSTALL_DIR%\%APP_JAR_NAME%" >nul
) else if not exist "%INSTALL_DIR%\%APP_JAR_NAME%" (
    echo [ArogyaPOS] ERROR: ArogyaPOS.jar not found. Build a release bundle first.
    exit /b 1
)

if exist "%SCRIPT_DIR%\%CONFIG_TEMPLATE_NAME%" if /I not "%SCRIPT_DIR%\%CONFIG_TEMPLATE_NAME%"=="%INSTALL_DIR%\%CONFIG_TEMPLATE_NAME%" (
    copy /Y "%SCRIPT_DIR%\%CONFIG_TEMPLATE_NAME%" "%INSTALL_DIR%\%CONFIG_TEMPLATE_NAME%" >nul
)

if exist "%SCRIPT_DIR%\docs\PHARMACY_CLIENT_USER_GUIDE.md" (
    copy /Y "%SCRIPT_DIR%\docs\PHARMACY_CLIENT_USER_GUIDE.md" "%INSTALL_DIR%\docs\PHARMACY_CLIENT_USER_GUIDE.md" >nul
)
if exist "%SCRIPT_DIR%\assets\arogyapos_icon.png" (
    if not exist "%INSTALL_DIR%\assets" mkdir "%INSTALL_DIR%\assets"
    copy /Y "%SCRIPT_DIR%\assets\arogyapos_icon.png" "%INSTALL_DIR%\assets\arogyapos_icon.png" >nul
)
if exist "%SCRIPT_DIR%\runtime" (
    if not exist "%INSTALL_DIR%\runtime" mkdir "%INSTALL_DIR%\runtime"
    xcopy /E /I /Y /Q "%SCRIPT_DIR%\runtime\*" "%INSTALL_DIR%\runtime" >nul
)
if exist "%SCRIPT_DIR%\ArogyaPOS.command" if /I not "%SCRIPT_DIR%\ArogyaPOS.command"=="%INSTALL_DIR%\ArogyaPOS.command" (
    copy /Y "%SCRIPT_DIR%\ArogyaPOS.command" "%INSTALL_DIR%\ArogyaPOS.command" >nul
)
if exist "%SCRIPT_DIR%\ArogyaPOS.bat" if /I not "%SCRIPT_DIR%\ArogyaPOS.bat"=="%INSTALL_DIR%\ArogyaPOS.bat" (
    copy /Y "%SCRIPT_DIR%\ArogyaPOS.bat" "%INSTALL_DIR%\ArogyaPOS.bat" >nul
)

call :ensureConfig
call :stageMedicineUpdate
exit /b 0

:resolveBundleJar
set "BUNDLE_JAR="
if exist "%SCRIPT_DIR%\%APP_JAR_NAME%" (
    set "BUNDLE_JAR=%SCRIPT_DIR%\%APP_JAR_NAME%"
    exit /b 0
)
if exist "%SCRIPT_DIR%\target\pos-1.0-SNAPSHOT.jar" (
    set "BUNDLE_JAR=%SCRIPT_DIR%\target\pos-1.0-SNAPSHOT.jar"
    exit /b 0
)
exit /b 0

:ensureConfig
if exist "%INSTALL_DIR%\config.properties" exit /b 0
if exist "%INSTALL_DIR%\%CONFIG_TEMPLATE_NAME%" (
    copy /Y "%INSTALL_DIR%\%CONFIG_TEMPLATE_NAME%" "%INSTALL_DIR%\config.properties" >nul
    exit /b 0
)
(
    echo db.url=jdbc:postgresql://localhost:5432/pos_db
    echo db.user=postgres
    echo db.password=
    echo db.pool.maxSize=10
    echo db.pool.minIdle=2
    echo db.pool.connectionTimeout=30000
    echo db.pool.idleTimeout=600000
    echo db.pool.maxLifetime=1800000
    echo app.name=ArogyaPOS
) > "%INSTALL_DIR%\config.properties"
exit /b 0

:stageMedicineUpdate
set "SOURCE_UPDATE="
if exist "%SCRIPT_DIR%\medicines_update.csv" set "SOURCE_UPDATE=%SCRIPT_DIR%\medicines_update.csv"
if not defined SOURCE_UPDATE if exist "%SCRIPT_DIR%\medicine_master_update.csv" set "SOURCE_UPDATE=%SCRIPT_DIR%\medicine_master_update.csv"
if not defined SOURCE_UPDATE if exist "%SCRIPT_DIR%\govt_medicines_update.csv" set "SOURCE_UPDATE=%SCRIPT_DIR%\govt_medicines_update.csv"
if defined SOURCE_UPDATE (
    copy /Y "%SOURCE_UPDATE%" "%INSTALL_DIR%\updates\%UPDATE_FILE_NAME%" >nul
    if /I "%SCRIPT_DIR%"=="%INSTALL_DIR%" if /I not "%SOURCE_UPDATE%"=="%INSTALL_DIR%\updates\%UPDATE_FILE_NAME%" (
        for /f %%I in ('powershell -NoProfile -Command "Get-Date -Format yyyyMMdd-HHmmss"') do set "UPDATE_STAMP=%%I"
        for %%F in ("%SOURCE_UPDATE%") do move /Y "%SOURCE_UPDATE%" "%%~dpnF_staged_!UPDATE_STAMP!%%~xF" >nul 2>&1
    )
)
exit /b 0

:createDesktopShortcut
set "VBS_RUNNER=%INSTALL_DIR%\run_silent.vbs"
(
echo Set WshShell = CreateObject("WScript.Shell"^)
echo WshShell.Run chr(34^) ^& "%INSTALL_DIR%\ArogyaPOS.bat" ^& chr(34^), 0
echo Set WshShell = Nothing
) > "%VBS_RUNNER%"
powershell -NoProfile -Command "$s=(New-Object -COM WScript.Shell).CreateShortcut('%DESKTOP_DIR%\ArogyaPOS.lnk');$s.TargetPath='wscript.exe';$s.Arguments='\"%VBS_RUNNER%\"';$s.WorkingDirectory='%INSTALL_DIR%';$s.Description='Start or update ArogyaPOS';$s.Save()" >nul 2>&1
exit /b 0

:ensureDatabase
set "PSQL_CMD="
set "PG_CTL_CMD="
set "INITDB_CMD="
set "CREATEDB_CMD="

if exist "%INSTALL_DIR%\runtime\pgsql\bin\psql.exe" (
    set "PSQL_CMD=%INSTALL_DIR%\runtime\pgsql\bin\psql.exe"
    set "PG_CTL_CMD=%INSTALL_DIR%\runtime\pgsql\bin\pg_ctl.exe"
    set "INITDB_CMD=%INSTALL_DIR%\runtime\pgsql\bin\initdb.exe"
    set "CREATEDB_CMD=%INSTALL_DIR%\runtime\pgsql\bin\createdb.exe"
) else (
    where psql >nul 2>&1
    if not errorlevel 1 (
        for /f "delims=" %%P in ('where psql') do set "PSQL_CMD=%%P"
        for %%F in ("!PSQL_CMD!") do set "PG_BIN_DIR=%%~dpF"
        set "PG_CTL_CMD=!PG_BIN_DIR!pg_ctl.exe"
        set "INITDB_CMD=!PG_BIN_DIR!initdb.exe"
        set "CREATEDB_CMD=!PG_BIN_DIR!createdb.exe"
    )
)

if defined INITDB_CMD if exist "!INITDB_CMD!" if not exist "%INSTALL_DIR%\pgdata\base" if /I "!INITDB_CMD!"=="%INSTALL_DIR%\runtime\pgsql\bin\initdb.exe" (
    if not exist "%INSTALL_DIR%\pgdata" mkdir "%INSTALL_DIR%\pgdata"
    "!INITDB_CMD!" -D "%INSTALL_DIR%\pgdata" -U postgres -A trust >nul 2>&1
)

if defined PG_CTL_CMD if exist "!PG_CTL_CMD!" if exist "%INSTALL_DIR%\pgdata\base" if /I "!PG_CTL_CMD!"=="%INSTALL_DIR%\runtime\pgsql\bin\pg_ctl.exe" (
    "!PG_CTL_CMD!" status -D "%INSTALL_DIR%\pgdata" >nul 2>&1
    if errorlevel 1 (
        "!PG_CTL_CMD!" start -D "%INSTALL_DIR%\pgdata" -l "%INSTALL_DIR%\pgsql.log" -o "-p %PG_PORT%" -w >nul 2>&1
    )
)

if not defined PSQL_CMD exit /b 0

set "PG_READY=0"
for /l %%I in (1,1,5) do (
    "!PSQL_CMD!" -h localhost -p %PG_PORT% -U postgres -c "SELECT 1;" >nul 2>&1
    if not errorlevel 1 (
        set "PG_READY=1"
        goto :pgReadyDone
    )
    timeout /t 1 /nobreak >nul
)
:pgReadyDone
if "!PG_READY!"=="0" exit /b 0

"!PSQL_CMD!" -h localhost -p %PG_PORT% -U postgres -lqt 2>nul | findstr /i /r /c:"^[ ]*pos_db[ ]*|" >nul 2>&1
if errorlevel 1 (
    if defined CREATEDB_CMD if exist "!CREATEDB_CMD!" (
        "!CREATEDB_CMD!" -h localhost -p %PG_PORT% -U postgres pos_db >nul 2>&1
    )
)
exit /b 0

:launchApp
set "JAVA_CMD="
if exist "%INSTALL_DIR%\runtime\java\bin\java.exe" (
    set "JAVA_CMD=%INSTALL_DIR%\runtime\java\bin\java.exe"
) else (
    where java >nul 2>&1
    if not errorlevel 1 for /f "delims=" %%J in ('where java') do set "JAVA_CMD=%%J"
)

if not defined JAVA_CMD (
    echo [ArogyaPOS] ERROR: Java 25 was not found. Use a full bundle or install Java 25 first.
    exit /b 1
)
for /f "tokens=3" %%V in ('"%JAVA_CMD%" -version 2^>^&1 ^| findstr /i "version"') do set "JAVA_VER_RAW=%%~V"
set "JAVA_VER_RAW=%JAVA_VER_RAW:"=%"
for /f "tokens=1 delims=." %%M in ("%JAVA_VER_RAW%") do set "JAVA_MAJOR=%%M"
if not defined JAVA_MAJOR (
    echo [ArogyaPOS] ERROR: Could not read the Java version from "%JAVA_CMD%".
    exit /b 1
)
if %JAVA_MAJOR% LSS 25 (
    echo [ArogyaPOS] ERROR: Java 25 is required. Found Java %JAVA_MAJOR%.
    exit /b 1
)

cd /d "%INSTALL_DIR%"
start /B "" "%JAVA_CMD%" -Xms256m -Xmx1024m -XX:+UseG1GC -jar "%APP_JAR_NAME%"
exit /b 0
