@echo off
setlocal
echo ========================================
echo   Tillio Emergency License Recovery
echo ========================================
echo.
echo NOTE: This tool will re-inject or activate a license key directly in the database.
echo IMPORTANT: Close the Tillio application before running this tool.
echo.

set "INSTALL_DIR=%~dp0"

if exist "%INSTALL_DIR%pom.xml" (
    :: ---- Engineering / Development Workspace ----
    echo [INFO] Running in Engineering/Development Workspace...
    set CP=target\test-classes;target\classes;target\dependency\*;lib\*
    java -cp "%CP%" com.saitech.pos.util.tools.LicenseRecoveryTool
) else (
    :: ---- Packaged Client Installation ----
    echo [INFO] Running in Packaged/Client Environment...

    :: Start bundled PostgreSQL (same way the app does)
    set "PGSQL_DIR=%INSTALL_DIR%pgsql"
    set "PGDATA=%USERPROFILE%\Tillio\data\pgdata"
    set "PGLOG=%USERPROFILE%\Tillio\logs\pgsql.log"
    if exist "%PGSQL_DIR%\bin\pg_ctl.exe" (
        echo [INFO] Starting bundled PostgreSQL database...
        "%PGSQL_DIR%\bin\pg_ctl.exe" -D "%PGDATA%" -l "%PGLOG%" start
        timeout /t 3 /nobreak >nul
    )

    :: Run the license recovery tool using bundled Java
    set CP=%INSTALL_DIR%app\*
    "%INSTALL_DIR%runtime\bin\java" -cp "%CP%" com.saitech.pos.util.tools.LicenseRecoveryTool
    set TOOL_EXIT=%ERRORLEVEL%

    :: Stop PostgreSQL if we started it
    if exist "%PGSQL_DIR%\bin\pg_ctl.exe" (
        echo [INFO] Stopping bundled PostgreSQL database...
        "%PGSQL_DIR%\bin\pg_ctl.exe" -D "%PGDATA%" stop -m fast >nul 2>&1
    )
)

echo.
pause
endlocal
