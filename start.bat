@echo off
setlocal EnableDelayedExpansion

title ArogyaPOS

set "APP_DIR=%USERPROFILE%\ArogyaPOS"
if not exist "%APP_DIR%" mkdir "%APP_DIR%"
set "MARKER_FILE=%APP_DIR%\.setup_complete"
set "CONFIG_FILE=%APP_DIR%\config.properties"

:: Ensure external config exists (do not overwrite).
:: The app loads %USERPROFILE%\ArogyaPOS\config.properties before the internal resource config.
if not exist "%CONFIG_FILE%" (
    set "SCRIPT_DIR=%~dp0"
    if exist "%SCRIPT_DIR%config.template.properties" (
        copy /Y "%SCRIPT_DIR%config.template.properties" "%CONFIG_FILE%" >nul
    ) else (
        (
            echo # ArogyaPOS External Configuration
            echo # Location: %%USERPROFILE%%\ArogyaPOS\config.properties
            echo #
            echo # IMPORTANT: Set db.password to the client machine's PostgreSQL password.
            echo.
            echo db.url=jdbc:postgresql://localhost:5432/pos_db
            echo db.user=postgres
            echo db.password=
            echo db.pool.maxSize=10
            echo db.pool.minIdle=2
            echo db.pool.connectionTimeout=30000
            echo db.pool.idleTimeout=600000
            echo db.pool.maxLifetime=1800000
            echo.
            echo app.name=ArogyaPOS
        ) > "%CONFIG_FILE%"
    )
)

:LaunchApp
:: Launch the Application
echo Launching ArogyaPOS...

if exist "ArogyaPOS.jar" (
    start /B javaw -Xms256m -Xmx1024m -XX:+UseG1GC -jar ArogyaPOS.jar
) else if exist "target\pos-1.0-SNAPSHOT.jar" (
    copy /Y "target\pos-1.0-SNAPSHOT.jar" "ArogyaPOS.jar"
    start /B javaw -Xms256m -Xmx1024m -XX:+UseG1GC -jar ArogyaPOS.jar
) else (
    echo [ERROR] ArogyaPOS.jar not found!
    echo Please ensure the application file is in the same folder as this launcher.
    pause
)

endlocal
