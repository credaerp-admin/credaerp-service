@echo off
setlocal
:: Windows Desktop Launcher Installer for ArogyaPOS

set "APP_NAME=ArogyaPOS"
set "APP_DIR=%~dp0.."
set "DESKTOP=%USERPROFILE%\Desktop"
set "ICON_PATH=%APP_DIR%\assets\arogyapos_icon.png"

echo ===================================================
echo         AROGYAPOS DESKTOP INSTALLER (WIN)
echo ===================================================
echo.

:: 1. Create the VBScript "Silent Bridge" to hide the CMD window
set "VBS_RUNNER=%APP_DIR%\scripts\run_silent.vbs"
echo Creating silent launch bridge at: %VBS_RUNNER%
(
echo Set WshShell = CreateObject("WScript.Shell"^)
echo WshShell.Run chr(34^) ^& "%APP_DIR%\start.bat" ^& chr(34^), 0
echo Set WshShell = Nothing
) > "%VBS_RUNNER%"

:: 2. Create the Desktop Shortcut using PowerShell
echo Creating shortcut on Desktop...
:: If they don't have .ico, Windows will default to the script icon,
:: but we point to the PNG as a best-effort (Windows 10/11 often handles this).
powershell -Command "$s=(New-Object -COM WScript.Shell).CreateShortcut('%DESKTOP%\%APP_NAME%.lnk');$s.TargetPath='wscript.exe';$s.Arguments='\"%VBS_RUNNER%\"';$s.WorkingDirectory='%APP_DIR%';$s.Description='Start ArogyaPOS';$s.Save()"

echo.
echo ---------------------------------------------------
echo INSTALLATION SUCCESSFUL!
echo ---------------------------------------------------
echo The '%APP_NAME%' shortcut is now on your Desktop.
echo Double-click it anytime to start the pharmacy POS.
echo.
echo NOTE: The terminal window will be hidden (Runs in background).
echo ===================================================
pause
