@echo off
setlocal EnableExtensions EnableDelayedExpansion

:: ============================================================
::       AROGYAPOS SELF-CONTAINED CLIENT INSTALLER (WIN)
::  Installs Java, PostgreSQL, and ArogyaPOS in one click.
:: ============================================================

set "SCRIPT_DIR=%~dp0"
for %%I in ("%SCRIPT_DIR%.") do set "SCRIPT_DIR=%%~fI"

if exist "%SCRIPT_DIR%\ArogyaPOS.jar" (
    set "BUNDLE_DIR=%SCRIPT_DIR%"
) else (
    for %%I in ("%SCRIPT_DIR%\..") do set "BUNDLE_DIR=%%~fI"
)

set "DEPLOY_DIR=%BUNDLE_DIR%\deploy"
if not exist "%DEPLOY_DIR%" set "DEPLOY_DIR=%SCRIPT_DIR%"

set "DOC_SOURCE_DIR=%BUNDLE_DIR%\docs"
set "ASSET_SOURCE_DIR=%BUNDLE_DIR%\assets"
set "INSTALL_DIR=%USERPROFILE%\ArogyaPOS"
set "DESKTOP_DIR=%USERPROFILE%\Desktop"
set "RUNTIME_DIR=%INSTALL_DIR%\runtime"
set "JAVA_DIR=%RUNTIME_DIR%\java"
set "PG_DIR=%RUNTIME_DIR%\pgsql"
set "PG_DATA_DIR=%INSTALL_DIR%\pgdata"
set "DB_NAME=pos_db"
set "DB_USER=postgres"
set "PG_PORT=5432"

echo ===================================================
echo      AROGYAPOS SELF-CONTAINED INSTALLER (WIN)
echo ===================================================
echo Source bundle : %BUNDLE_DIR%
echo Install path  : %INSTALL_DIR%
echo.

call :resolveJar
if not defined APP_JAR_SRC (
    echo [ERROR] ArogyaPOS.jar was not found.
    echo Place the built application JAR in the same folder as this installer.
    pause
    exit /b 1
)

:: ============================================================
:: STEP 1: JAVA RUNTIME
:: ============================================================
echo.
echo ==^> Step 1/5: Checking Java Runtime...

set "JAVA_CMD=java"
set "JAVA_INSTALL_NEEDED=0"

where java >nul 2>&1
if errorlevel 1 (
    echo [!!] Java not found on this system
    set "JAVA_INSTALL_NEEDED=1"
) else (
    for /f "tokens=3" %%v in ('java -version 2^>^&1 ^| findstr /i "version"') do (
        set "JAVA_VER_RAW=%%~v"
    )
    for /f "tokens=1 delims=." %%m in ("!JAVA_VER_RAW!") do set "JAVA_MAJOR=%%m"
    if !JAVA_MAJOR! GEQ 17 (
        echo [OK] Java !JAVA_MAJOR! found
    ) else (
        echo [!!] Java !JAVA_MAJOR! found but Java 17+ is required
        set "JAVA_INSTALL_NEEDED=1"
    )
)

if "!JAVA_INSTALL_NEEDED!"=="1" (
    if exist "%BUNDLE_DIR%\runtime\java" (
        echo ==^> Installing bundled Java runtime...
        if not exist "%JAVA_DIR%" mkdir "%JAVA_DIR%"
        xcopy /E /I /Y /Q "%BUNDLE_DIR%\runtime\java" "%JAVA_DIR%" >nul
        set "JAVA_CMD=%JAVA_DIR%\bin\java.exe"
        echo [OK] Bundled Java installed to %JAVA_DIR%
    ) else if exist "%BUNDLE_DIR%\runtime\jre.zip" (
        echo ==^> Extracting bundled Java runtime...
        if not exist "%JAVA_DIR%" mkdir "%JAVA_DIR%"
        powershell -NoProfile -Command "Expand-Archive -Path '%BUNDLE_DIR%\runtime\jre.zip' -DestinationPath '%JAVA_DIR%' -Force"
        :: Handle single root folder inside zip
        for /d %%D in ("%JAVA_DIR%\*") do (
            if exist "%%D\bin\java.exe" (
                robocopy "%%D" "%JAVA_DIR%" /E /MOVE /NFL /NDL /NJH /NJS >nul 2>&1
            )
        )
        set "JAVA_CMD=%JAVA_DIR%\bin\java.exe"
        echo [OK] Bundled Java extracted to %JAVA_DIR%
    ) else (
        echo ==^> Downloading Java 17 ^(Adoptium/Temurin^)...
        if not exist "%RUNTIME_DIR%" mkdir "%RUNTIME_DIR%"
        set "JRE_URL=https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jre/hotspot/normal/eclipse"
        powershell -NoProfile -Command "[Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12; Invoke-WebRequest -Uri '!JRE_URL!' -OutFile '%RUNTIME_DIR%\jre.zip'"
        if not exist "%RUNTIME_DIR%\jre.zip" (
            echo [ERROR] Failed to download Java. Install Java 17 manually and re-run.
            pause
            exit /b 1
        )
        if not exist "%JAVA_DIR%" mkdir "%JAVA_DIR%"
        powershell -NoProfile -Command "Expand-Archive -Path '%RUNTIME_DIR%\jre.zip' -DestinationPath '%JAVA_DIR%' -Force"
        del /Q "%RUNTIME_DIR%\jre.zip" 2>nul
        :: Handle single root folder
        for /d %%D in ("%JAVA_DIR%\*") do (
            if exist "%%D\bin\java.exe" (
                robocopy "%%D" "%JAVA_DIR%" /E /MOVE /NFL /NDL /NJH /NJS >nul 2>&1
            )
        )
        set "JAVA_CMD=%JAVA_DIR%\bin\java.exe"
        echo [OK] Java 17 downloaded and installed to %JAVA_DIR%
    )
)

:: Verify Java
"!JAVA_CMD!" -version >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Java installation failed. Install Java 17 manually and retry.
    pause
    exit /b 1
)
echo [OK] Java verified

:: ============================================================
:: STEP 2: POSTGRESQL
:: ============================================================
echo.
echo ==^> Step 2/5: Checking PostgreSQL...

set "PSQL_CMD="
set "PG_CTL_CMD="
set "INITDB_CMD="
set "PG_INSTALL_NEEDED=0"

where psql >nul 2>&1
if not errorlevel 1 (
    for /f "delims=" %%P in ('where psql') do set "PSQL_CMD=%%P"
    for %%F in ("!PSQL_CMD!") do set "PG_BIN_DIR=%%~dpF"
    set "PG_CTL_CMD=!PG_BIN_DIR!pg_ctl.exe"
    set "INITDB_CMD=!PG_BIN_DIR!initdb.exe"
    echo [OK] PostgreSQL found at !PSQL_CMD!
) else if exist "C:\Program Files\PostgreSQL\17\bin\psql.exe" (
    set "PSQL_CMD=C:\Program Files\PostgreSQL\17\bin\psql.exe"
    set "PG_CTL_CMD=C:\Program Files\PostgreSQL\17\bin\pg_ctl.exe"
    set "INITDB_CMD=C:\Program Files\PostgreSQL\17\bin\initdb.exe"
    echo [OK] PostgreSQL found at C:\Program Files\PostgreSQL\17\
) else if exist "C:\Program Files\PostgreSQL\16\bin\psql.exe" (
    set "PSQL_CMD=C:\Program Files\PostgreSQL\16\bin\psql.exe"
    set "PG_CTL_CMD=C:\Program Files\PostgreSQL\16\bin\pg_ctl.exe"
    set "INITDB_CMD=C:\Program Files\PostgreSQL\16\bin\initdb.exe"
    echo [OK] PostgreSQL found at C:\Program Files\PostgreSQL\16\
) else if exist "C:\Program Files\PostgreSQL\15\bin\psql.exe" (
    set "PSQL_CMD=C:\Program Files\PostgreSQL\15\bin\psql.exe"
    set "PG_CTL_CMD=C:\Program Files\PostgreSQL\15\bin\pg_ctl.exe"
    set "INITDB_CMD=C:\Program Files\PostgreSQL\15\bin\initdb.exe"
    echo [OK] PostgreSQL found at C:\Program Files\PostgreSQL\15\
) else (
    set "PG_INSTALL_NEEDED=1"
)

if "!PG_INSTALL_NEEDED!"=="1" (
    if exist "%BUNDLE_DIR%\runtime\pgsql" (
        echo ==^> Installing bundled PostgreSQL...
        if not exist "%PG_DIR%" mkdir "%PG_DIR%"
        xcopy /E /I /Y /Q "%BUNDLE_DIR%\runtime\pgsql" "%PG_DIR%" >nul
        set "PSQL_CMD=%PG_DIR%\bin\psql.exe"
        set "PG_CTL_CMD=%PG_DIR%\bin\pg_ctl.exe"
        set "INITDB_CMD=%PG_DIR%\bin\initdb.exe"
        echo [OK] Bundled PostgreSQL installed to %PG_DIR%
    ) else if exist "%BUNDLE_DIR%\runtime\pgsql.zip" (
        echo ==^> Extracting bundled PostgreSQL...
        if not exist "%PG_DIR%" mkdir "%PG_DIR%"
        powershell -NoProfile -Command "Expand-Archive -Path '%BUNDLE_DIR%\runtime\pgsql.zip' -DestinationPath '%PG_DIR%' -Force"
        :: Handle single root folder inside zip
        for /d %%D in ("%PG_DIR%\pgsql") do (
            if exist "%%D\bin\psql.exe" (
                robocopy "%%D" "%PG_DIR%" /E /MOVE /NFL /NDL /NJH /NJS >nul 2>&1
            )
        )
        set "PSQL_CMD=%PG_DIR%\bin\psql.exe"
        set "PG_CTL_CMD=%PG_DIR%\bin\pg_ctl.exe"
        set "INITDB_CMD=%PG_DIR%\bin\initdb.exe"
        echo [OK] Bundled PostgreSQL extracted to %PG_DIR%
    ) else (
        echo [!!] PostgreSQL not found and not bundled.
        echo [!!] Please download PostgreSQL from https://www.postgresql.org/download/windows/
        echo [!!] Install it, then re-run this installer.
        echo.
        echo Press any key to continue installing the app ^(PostgreSQL must be set up before first launch^)...
        pause >nul
    )
)

:: Initialize PostgreSQL data if using bundled PG
if defined INITDB_CMD if exist "!INITDB_CMD!" if "!PG_CTL_CMD!"=="%PG_DIR%\bin\pg_ctl.exe" (
    if not exist "%PG_DATA_DIR%\base" (
        echo ==^> Initializing local PostgreSQL database cluster...
        if not exist "%PG_DATA_DIR%" mkdir "%PG_DATA_DIR%"
        "!INITDB_CMD!" -D "%PG_DATA_DIR%" -U postgres -A trust >nul 2>&1
        echo [OK] PostgreSQL data cluster initialized
    )
)

:: Start bundled PostgreSQL
if "!PG_CTL_CMD!"=="%PG_DIR%\bin\pg_ctl.exe" if exist "%PG_DATA_DIR%\base" (
    "!PG_CTL_CMD!" status -D "%PG_DATA_DIR%" >nul 2>&1
    if errorlevel 1 (
        echo ==^> Starting local PostgreSQL server...
        "!PG_CTL_CMD!" start -D "%PG_DATA_DIR%" -l "%INSTALL_DIR%\pgsql.log" -o "-p %PG_PORT%" -w >nul 2>&1
        echo [OK] PostgreSQL started on port %PG_PORT%
    )
)

:: Create database if psql is available
if defined PSQL_CMD if exist "!PSQL_CMD!" (
    "!PSQL_CMD!" -h localhost -p %PG_PORT% -U postgres -c "SELECT 1;" >nul 2>&1
    if not errorlevel 1 (
        "!PSQL_CMD!" -h localhost -p %PG_PORT% -U postgres -lqt 2>nul | findstr /c:"%DB_NAME%" >nul 2>&1
        if errorlevel 1 (
            echo ==^> Creating application database '%DB_NAME%'...
            "!PSQL_CMD!" -h localhost -p %PG_PORT% -U postgres -c "CREATE DATABASE %DB_NAME%;" >nul 2>&1
            echo [OK] Database '%DB_NAME%' created
        ) else (
            echo [OK] Database '%DB_NAME%' already exists
        )
    ) else (
        echo [!!] PostgreSQL not responding. Database will be created on first launch.
    )
)

:: ============================================================
:: STEP 3: INSTALL APPLICATION FILES
:: ============================================================
echo.
echo ==^> Step 3/5: Installing ArogyaPOS application...

if not exist "%INSTALL_DIR%" mkdir "%INSTALL_DIR%"
if not exist "%INSTALL_DIR%\docs" mkdir "%INSTALL_DIR%\docs"

copy /Y "%APP_JAR_SRC%" "%INSTALL_DIR%\ArogyaPOS.jar" >nul

:: Create start.bat that uses bundled Java if available
(
echo @echo off
echo setlocal EnableDelayedExpansion
echo title ArogyaPOS
echo set "APP_DIR=%%USERPROFILE%%\ArogyaPOS"
echo.
echo :: Use bundled Java if it exists
echo if exist "%%APP_DIR%%\runtime\java\bin\java.exe" ^(
echo     set "JAVA_HOME=%%APP_DIR%%\runtime\java"
echo     set "PATH=%%JAVA_HOME%%\bin;%%PATH%%"
echo ^)
echo.
echo :: Start bundled PostgreSQL if it exists
echo if exist "%%APP_DIR%%\runtime\pgsql\bin\pg_ctl.exe" if exist "%%APP_DIR%%\pgdata\base" ^(
echo     "%%APP_DIR%%\runtime\pgsql\bin\pg_ctl.exe" status -D "%%APP_DIR%%\pgdata" ^>nul 2^>^&1
echo     if errorlevel 1 ^(
echo         "%%APP_DIR%%\runtime\pgsql\bin\pg_ctl.exe" start -D "%%APP_DIR%%\pgdata" -l "%%APP_DIR%%\pgsql.log" -o "-p 5432" -w ^>nul 2^>^&1
echo     ^)
echo ^)
echo.
echo :: Ensure config exists
echo if not exist "%%APP_DIR%%" mkdir "%%APP_DIR%%"
echo set "CONFIG_FILE=%%APP_DIR%%\config.properties"
echo if not exist "%%CONFIG_FILE%%" ^(
echo     ^(
echo         echo db.url=jdbc:postgresql://localhost:5432/pos_db
echo         echo db.user=postgres
echo         echo db.password=
echo         echo db.pool.maxSize=10
echo         echo db.pool.minIdle=2
echo         echo db.pool.connectionTimeout=30000
echo         echo db.pool.idleTimeout=600000
echo         echo db.pool.maxLifetime=1800000
echo         echo app.name=ArogyaPOS
echo     ^) ^> "%%CONFIG_FILE%%"
echo ^)
echo.
echo cd /d "%%APP_DIR%%"
echo echo Launching ArogyaPOS...
echo if exist "ArogyaPOS.jar" ^(
echo     start /B javaw -Xms256m -Xmx1024m -XX:+UseG1GC -jar ArogyaPOS.jar
echo ^) else ^(
echo     echo [ERROR] ArogyaPOS.jar not found!
echo     pause
echo ^)
echo endlocal
) > "%INSTALL_DIR%\start.bat"

:: Copy start.sh for cross-platform
if exist "%BUNDLE_DIR%\start.sh" copy /Y "%BUNDLE_DIR%\start.sh" "%INSTALL_DIR%\start.sh" >nul

:: Copy updater
if exist "%DEPLOY_DIR%\update_arogya.bat" copy /Y "%DEPLOY_DIR%\update_arogya.bat" "%INSTALL_DIR%\update_arogya.bat" >nul
if exist "%DEPLOY_DIR%\update_arogya.sh" copy /Y "%DEPLOY_DIR%\update_arogya.sh" "%INSTALL_DIR%\update_arogya.sh" >nul

:: Config
if exist "%DEPLOY_DIR%\config.template.properties" if not exist "%INSTALL_DIR%\config.properties" (
    copy /Y "%DEPLOY_DIR%\config.template.properties" "%INSTALL_DIR%\config.properties" >nul
)

:: Client guide only
if exist "%DOC_SOURCE_DIR%\PHARMACY_CLIENT_USER_GUIDE.md" copy /Y "%DOC_SOURCE_DIR%\PHARMACY_CLIENT_USER_GUIDE.md" "%INSTALL_DIR%\docs\PHARMACY_CLIENT_USER_GUIDE.md" >nul

:: App icon
if exist "%ASSET_SOURCE_DIR%\arogyapos_icon.png" (
    if not exist "%INSTALL_DIR%\assets" mkdir "%INSTALL_DIR%\assets"
    copy /Y "%ASSET_SOURCE_DIR%\arogyapos_icon.png" "%INSTALL_DIR%\assets\arogyapos_icon.png" >nul
)

echo [OK] Application files installed

:: ============================================================
:: STEP 4: SET ENVIRONMENT VARIABLES
:: ============================================================
echo.
echo ==^> Step 4/5: Configuring environment...

:: Add bundled Java to user PATH if we installed it
if exist "%JAVA_DIR%\bin\java.exe" (
    echo [OK] Setting JAVA_HOME for current user...
    setx JAVA_HOME "%JAVA_DIR%" >nul 2>&1
    :: Add to user PATH if not already there
    for /f "tokens=2*" %%A in ('reg query "HKCU\Environment" /v Path 2^>nul') do set "CURRENT_PATH=%%B"
    echo !CURRENT_PATH! | findstr /i /c:"%JAVA_DIR%\bin" >nul 2>&1
    if errorlevel 1 (
        setx PATH "%JAVA_DIR%\bin;!CURRENT_PATH!" >nul 2>&1
        echo [OK] Java added to user PATH
    )
    :: Set for current session
    set "JAVA_HOME=%JAVA_DIR%"
    set "PATH=%JAVA_DIR%\bin;%PATH%"
)

:: Add bundled PostgreSQL to user PATH if we installed it
if exist "%PG_DIR%\bin\psql.exe" (
    for /f "tokens=2*" %%A in ('reg query "HKCU\Environment" /v Path 2^>nul') do set "CURRENT_PATH=%%B"
    echo !CURRENT_PATH! | findstr /i /c:"%PG_DIR%\bin" >nul 2>&1
    if errorlevel 1 (
        setx PATH "%PG_DIR%\bin;!CURRENT_PATH!" >nul 2>&1
        echo [OK] PostgreSQL added to user PATH
    )
    set "PATH=%PG_DIR%\bin;%PATH%"
)

echo [OK] Environment configured

:: ============================================================
:: STEP 5: CREATE DESKTOP SHORTCUTS
:: ============================================================
echo.
echo ==^> Step 5/5: Creating desktop shortcuts...

:: VBS runner for silent launch
set "VBS_RUNNER=%INSTALL_DIR%\run_silent.vbs"
(
echo Set WshShell = CreateObject("WScript.Shell"^)
echo WshShell.Run chr(34^) ^& "%INSTALL_DIR%\start.bat" ^& chr(34^), 0
echo Set WshShell = Nothing
) > "%VBS_RUNNER%"

powershell -NoProfile -Command "$s=(New-Object -COM WScript.Shell).CreateShortcut('%DESKTOP_DIR%\ArogyaPOS.lnk');$s.TargetPath='wscript.exe';$s.Arguments='\"%VBS_RUNNER%\"';$s.WorkingDirectory='%INSTALL_DIR%';$s.Description='Start ArogyaPOS';$s.Save()"
powershell -NoProfile -Command "$s=(New-Object -COM WScript.Shell).CreateShortcut('%DESKTOP_DIR%\Update ArogyaPOS.lnk');$s.TargetPath='%INSTALL_DIR%\update_arogya.bat';$s.WorkingDirectory='%INSTALL_DIR%';$s.Description='Update ArogyaPOS';$s.Save()"

echo [OK] Desktop shortcuts created

:: ============================================================
:: DONE
:: ============================================================
echo.
echo ===================================================
echo          INSTALLATION COMPLETE
echo ===================================================
echo.
echo   App installed to:  %INSTALL_DIR%
echo.
echo   Desktop shortcuts:
echo     %DESKTOP_DIR%\ArogyaPOS.lnk
echo     %DESKTOP_DIR%\Update ArogyaPOS.lnk
echo.
echo   What was set up:
if exist "%JAVA_DIR%\bin\java.exe" echo     [x] Java runtime (bundled)
if not exist "%JAVA_DIR%\bin\java.exe" echo     [x] Java runtime (system)
if exist "%PG_DIR%\bin\psql.exe" echo     [x] PostgreSQL (bundled)
if not exist "%PG_DIR%\bin\psql.exe" echo     [x] PostgreSQL (system)
echo     [x] ArogyaPOS application
echo     [x] Desktop shortcuts
echo     [x] Environment variables
echo.
echo   Important:
echo     - First launch takes 3-5 minutes (medicine database loading)
echo     - Do not close the app during the first launch
echo     - Config: %INSTALL_DIR%\config.properties
echo     - User guide: %INSTALL_DIR%\docs\PHARMACY_CLIENT_USER_GUIDE.md
echo.
echo   To start: double-click 'ArogyaPOS' on your Desktop
echo ===================================================
echo.
pause
exit /b 0

:resolveJar
if exist "%BUNDLE_DIR%\ArogyaPOS.jar" (
    set "APP_JAR_SRC=%BUNDLE_DIR%\ArogyaPOS.jar"
    goto :eof
)
if exist "%BUNDLE_DIR%\target\pos-1.0-SNAPSHOT.jar" (
    set "APP_JAR_SRC=%BUNDLE_DIR%\target\pos-1.0-SNAPSHOT.jar"
    goto :eof
)
if exist "%SCRIPT_DIR%\ArogyaPOS.jar" (
    set "APP_JAR_SRC=%SCRIPT_DIR%\ArogyaPOS.jar"
    goto :eof
)
goto :eof
