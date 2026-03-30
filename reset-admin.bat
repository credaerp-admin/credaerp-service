@echo off
setlocal
echo ========================================
echo   ArogyaPOS Emergency Admin Recovery
echo ========================================
echo.
echo NOTE: This tool will reset the administrator password directly in the database.
echo Close the application before running this tool.
echo.

if exist "ArogyaPOS.jar" (
    echo This script is intentionally not supported from the installed client bundle.
    echo Run it only from the engineering workspace where test classes are present.
    exit /b 1
) else (
    set CP="target/test-classes;target/classes;target/dependency/*;lib/*"
)
java -cp %CP% com.saitech.pos.util.tools.AdminResetTool

echo.
pause
endlocal
