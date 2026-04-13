@echo off
TITLE ArogyaPOS Medicine Database Sync
:: ArogyaPOS Single-Click Medicine Database Sync for Windows

:: CONFIGURATION - CHANGE THIS TO YOUR LIVE SERVER URL
SET SERVER_URL=https://raw.githubusercontent.com/saikatmac/ArogyaPOS-Master/main/latest_medicines.csv
SET UPDATE_DIR=updates
SET UPDATE_FILE=%UPDATE_DIR%\medicines_update.csv

echo -----------------------------------------------
echo  ArogyaPOS Medicine Database Sync System
echo -----------------------------------------------

:: Ensure update directory exists
if not exist "%UPDATE_DIR%" mkdir "%UPDATE_DIR%"

:: Check internet connection
echo Checking internet connection...
ping google.com -n 1 > nul
if errorlevel 1 (
    echo [ERROR] No internet connection detected. Please connect to the internet and try again.
    pause
    exit /b 1
)

echo Connection established. Fetching latest database...

:: Download the file using powershell (native in Windows)
powershell -Command "Invoke-WebRequest -Uri '%SERVER_URL%' -OutFile '%UPDATE_FILE%'"

if %ERRORLEVEL% EQU 0 (
    echo [SUCCESS] Update file downloaded successfully to %UPDATE_FILE%
    echo The updates will be applied automatically the next time you start ArogyaPOS.
) else (
    echo [ERROR] Failed to download the update. Please check the SERVER_URL or your network.
)

echo -----------------------------------------------
pause
