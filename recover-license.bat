@echo off
echo ========================================
echo   ArogyaPOS Emergency License Recovery
echo ========================================
echo.
echo NOTE: This tool will re-inject or activate a license key directly in the database.
echo.

set CP="target/classes;target/dependency/*;lib/*"
java -cp %CP% com.saitech.pos.util.tools.LicenseRecoveryTool

echo.
pause
