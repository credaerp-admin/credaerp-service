@echo off
setlocal
color 0B
title ArogyaPOS Automated Updater
echo =======================================================
echo          ArogyaPOS Zero-Loss Update Utility
echo =======================================================
echo.

:: STEP 1: Check if the update file exists
if not exist "ArogyaPOS_update.jar" (
    color 0C
    echo [ERROR] The new update file "ArogyaPOS_update.jar" was not found!
    echo Please make sure you placed the update file in the same folder as this script.
    echo.
    pause
    exit /b
)

:: STEP 2: Warn the user
echo [WARNING] This will close the application to apply the update.
echo Please ensure no active bills are left unsaved.
echo.
pause

:: STEP 3: Close running instances of the application gracefully
echo.
echo [1/4] Closing ArogyaPOS if it is running...
taskkill /F /IM "javaw.exe" /FI "WINDOWTITLE eq *ArogyaPOS*" >nul 2>&1
timeout /t 2 /nobreak >nul

:: STEP 4: Backup the existing application version (Rollback safety)
echo [2/4] Creating backup of current version...
if exist "ArogyaPOS.jar" (
    copy /Y "ArogyaPOS.jar" "ArogyaPOS_backup.jar" >nul
    if errorlevel 1 (
        color 0C
        echo [ERROR] Failed to backup current version. Ensure the app is completely closed.
        pause
        exit /b
    )
    echo       Backup created as "ArogyaPOS_backup.jar".
) else (
    echo       First time installation or jar missing. Proceeding...
)

:: STEP 5: Apply the Update
echo [3/4] Applying new ArogyaPOS patch...
move /Y "ArogyaPOS_update.jar" "ArogyaPOS.jar" >nul
if errorlevel 1 (
    color 0C
    echo [ERROR] Failed to apply update. File might be locked.
    pause
    exit /b
)

:: STEP 6: Clean up and Restart
echo [4/4] Update successful! Restarting ArogyaPOS...
timeout /t 2 /nobreak >nul

:: Launch the updated app via the standard launcher
if exist "start.bat" (
    start "" "start.bat"
) else (
    start javaw -jar ArogyaPOS.jar
)

color 0A
echo.
echo =======================================================
echo    UPDATE COMPLETE! ArogyaPOS is now restarting.
echo =======================================================
timeout /t 3 /nobreak >nul
exit
