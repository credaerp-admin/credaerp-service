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
    set CP="ArogyaPOS.jar"
) else (
    set CP="target/classes;target/dependency/*;lib/*"
)
java -cp %CP% com.saitech.pos.util.tools.AdminResetTool

echo.
pause
endlocal
