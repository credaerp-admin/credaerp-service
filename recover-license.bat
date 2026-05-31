@echo off
setlocal
echo ========================================
echo   Tillio Emergency License Recovery
echo ========================================
echo.
echo NOTE: This tool will re-inject or activate a license key directly in the database.
echo.

if not exist "pom.xml" (
    echo This script must only be run from the engineering workspace.
    exit /b 1
) else (
    set CP="target/test-classes;target/classes;target/dependency/*;lib/*"
)
java -cp %CP% com.saitech.pos.util.tools.LicenseRecoveryTool

echo.
pause
endlocal
