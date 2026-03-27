@echo off
echo ========================================
echo   ArogyaPOS Emergency Admin Recovery
echo ========================================
echo.
echo NOTE: This tool will reset the administrator password directly in the database.
echo Close the application before running this tool.
echo.

set CP="target/classes;target/dependency/*;lib/*"
java -cp %CP% com.saitech.pos.util.tools.AdminResetTool

echo.
pause
