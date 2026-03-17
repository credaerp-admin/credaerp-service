@echo off
:: setup_data.bat - Lightweight data setup utility for ArogyaPOS

set ACTION=%1
set FILE_PATH=%2

if "%ACTION%"=="" (
    echo ArogyaPOS Data Portability Utility
    echo ---------------------------------
    echo Usage: setup_data.bat ^<export^|import^> [file_path]
    echo.
    echo Example (Export): setup_data.bat export my_medicines.csv
    echo Example (Import): setup_data.bat import my_medicines.csv
    exit /b 1
)

set JAR_FILE=target\pos-1.0-SNAPSHOT.jar

if not exist "%JAR_FILE%" (
    set JAR_FILE=pos-1.0-SNAPSHOT.jar
)

if not exist "%JAR_FILE%" (
    echo Error: Application JAR not found. Ensure you are in the project root or deployment folder.
    exit /b 1
)

echo Executing %ACTION%...
java -cp "%JAR_FILE%" com.saitech.pos.util.DataPortabilityUtil %ACTION% %FILE_PATH%
