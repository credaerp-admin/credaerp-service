@echo off
setlocal
echo ========================================
echo   ArogyaPOS Emergency License Recovery
echo ========================================
echo.
echo NOTE: This tool will re-inject or activate a license key directly in the database.
echo.

if exist "ArogyaPOS.jar" (
    echo This script is intentionally not supported from the installed client bundle.
    echo Run it only from the engineering workspace where test classes are present.
    exit /b 1
) else (
    set CP="target/test-classes;target/classes;target/dependency/*;lib/*"
)
java -cp %CP% com.saitech.pos.util.tools.LicenseRecoveryTool

echo.
pause
endlocal
