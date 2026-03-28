@echo off
setlocal
echo ========================================
echo   ArogyaPOS Emergency License Recovery
echo ========================================
echo.
echo NOTE: This tool will re-inject or activate a license key directly in the database.
echo.

if exist "ArogyaPOS.jar" (
    set CP="ArogyaPOS.jar"
) else (
    set CP="target/classes;target/dependency/*;lib/*"
)
java -cp %CP% com.saitech.pos.util.tools.LicenseRecoveryTool

echo.
pause
endlocal
