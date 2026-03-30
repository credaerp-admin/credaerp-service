@echo off
setlocal EnableDelayedExpansion

title ArogyaPOS

set "APP_DIR=%USERPROFILE%\ArogyaPOS"
if not exist "%APP_DIR%" mkdir "%APP_DIR%"
set "MARKER_FILE=%APP_DIR%\.setup_complete"

if exist "%MARKER_FILE%" goto LaunchApp

:: ---------------- First Time Setup ----------------
echo ===================================================
echo         AROGYAPOS 1-MINUTE CLIENT SETUP
echo ===================================================
echo.

:: 1. Ask for Pharmacy Name
set /p PHARM_NAME="Enter Pharmacy Name (e.g. Apollo Pharmacy): "

:: 2. Generate Username
set USERNAME=%PHARM_NAME: =%
for %%A in (a b c d e f g h i j k l m n o p q r s t u v w x y z) do set USERNAME=!USERNAME:%%A=%%A!
set USERNAME=admin_%USERNAME%

:: 3. Generate Random 8-character Password
set "chars=ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!@#"
set "PASSWORD="
for /L %%i in (1,1,8) do (
    set /a "rand=!random! %% 65"
    for %%j in (!rand!) do set "PASSWORD=!PASSWORD!!chars:~%%j,1!"
)

:: 4. Write credentials to first_boot.properties
set "BOOT_FILE=%APP_DIR%\first_boot.properties"
echo admin.user=%USERNAME% > "%BOOT_FILE%"
echo admin.password=%PASSWORD% >> "%BOOT_FILE%"

echo.
echo ===================================================
echo                 SETUP COMPLETE
echo ===================================================
echo Please copy these credentials. They will be 
echo permanently deleted from memory after first boot!
echo.
echo Username: %USERNAME%
echo Password: %PASSWORD%
echo.
echo ===================================================
pause >nul

:: Mark setup as complete so this prompt never shows again
echo setup_done > "%MARKER_FILE%"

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
