@echo off
setlocal
echo ========================================
echo   Tillio Emergency Admin Recovery
echo ========================================
echo.
echo NOTE: This tool will reset the administrator password directly in the database.
echo Close the application before running this tool.
echo.

if not exist "pom.xml" (
    echo This script must only be run from the engineering workspace.
    exit /b 1
) else (
    set CP="target/test-classes;target/classes;target/dependency/*;lib/*"
)
java -cp %CP% com.saitech.pos.util.tools.AdminResetTool

echo.
pause
endlocal
