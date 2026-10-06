@echo off
setlocal
echo ========================================
echo   CredaERP Emergency Admin Recovery
echo ========================================
echo.
echo NOTE: This tool will reset the administrator password directly in the database.
echo IMPORTANT: Close the CredaERP application before running this tool.
echo.

set "INSTALL_DIR=%~dp0"

if exist "%INSTALL_DIR%pom.xml" (
    :: ---- Engineering / Development Workspace ----
    echo [INFO] Running in Engineering/Development Workspace...
    set CP=target\test-classes;target\classes;target\dependency\*;lib\*
    java -cp "%CP%" com.saitech.pos.util.tools.AdminResetTool
) else (
    :: ---- Packaged Client Installation ----
    echo [INFO] Running in Packaged/Client Environment...

    :: Support tools are bundled under the jpackage app directory.
    set "APP_DIR=%INSTALL_DIR%"
    if exist "%INSTALL_DIR%..\runtime\bin\java.exe" set "APP_DIR=%INSTALL_DIR%"
    set "RUNTIME_DIR=%INSTALL_DIR%..\runtime"
    if exist "%INSTALL_DIR%runtime\bin\java.exe" set "RUNTIME_DIR=%INSTALL_DIR%runtime"
    echo [INFO] Using the client-installed PostgreSQL service.

    :: Run the reset tool using bundled Java
    set CP=%APP_DIR%*
    "%RUNTIME_DIR%\bin\java" -cp "%CP%" com.saitech.pos.util.tools.AdminResetTool
)

echo.
pause
endlocal
