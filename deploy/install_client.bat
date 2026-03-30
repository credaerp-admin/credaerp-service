@echo off
setlocal EnableExtensions EnableDelayedExpansion

set "SCRIPT_DIR=%~dp0"
for %%I in ("%SCRIPT_DIR%.") do set "SCRIPT_DIR=%%~fI"

if exist "%SCRIPT_DIR%ArogyaPOS.jar" (
    set "BUNDLE_DIR=%SCRIPT_DIR%"
) else (
    for %%I in ("%SCRIPT_DIR%..") do set "BUNDLE_DIR=%%~fI\"
)

set "DEPLOY_DIR=%BUNDLE_DIR%deploy\"
if not exist "%DEPLOY_DIR%" set "DEPLOY_DIR=%SCRIPT_DIR%"

set "DOC_SOURCE_DIR=%BUNDLE_DIR%docs\"
set "ASSET_SOURCE_DIR=%BUNDLE_DIR%assets\"
set "INSTALL_DIR=%USERPROFILE%\ArogyaPOS"
set "DESKTOP_DIR=%USERPROFILE%\Desktop"

call :resolveJar
if not defined APP_JAR_SRC (
    echo [ERROR] ArogyaPOS.jar was not found.
    echo Place the built application JAR in the same folder as this installer or build the release bundle first.
    exit /b 1
)

echo ===================================================
echo         AROGYAPOS CLIENT INSTALLER (WIN)
echo ===================================================
echo Source bundle : %BUNDLE_DIR%
echo Install path  : %INSTALL_DIR%
echo.

if not exist "%INSTALL_DIR%" mkdir "%INSTALL_DIR%"
if not exist "%INSTALL_DIR%\docs" mkdir "%INSTALL_DIR%\docs"

copy /Y "%APP_JAR_SRC%" "%INSTALL_DIR%\ArogyaPOS.jar" >nul
copy /Y "%BUNDLE_DIR%start.bat" "%INSTALL_DIR%\start.bat" >nul
copy /Y "%BUNDLE_DIR%start.sh" "%INSTALL_DIR%\start.sh" >nul
copy /Y "%DEPLOY_DIR%update_arogya.bat" "%INSTALL_DIR%\update_arogya.bat" >nul
copy /Y "%DEPLOY_DIR%update_arogya.sh" "%INSTALL_DIR%\update_arogya.sh" >nul
if exist "%DEPLOY_DIR%config.template.properties" if not exist "%INSTALL_DIR%\config.properties" (
    copy /Y "%DEPLOY_DIR%config.template.properties" "%INSTALL_DIR%\config.properties" >nul
)

if exist "%DOC_SOURCE_DIR%PHARMACY_CLIENT_USER_GUIDE.md" copy /Y "%DOC_SOURCE_DIR%PHARMACY_CLIENT_USER_GUIDE.md" "%INSTALL_DIR%\docs\PHARMACY_CLIENT_USER_GUIDE.md" >nul
if exist "%DOC_SOURCE_DIR%DEPLOYMENT_ENGINEER_GUIDE.md" copy /Y "%DOC_SOURCE_DIR%DEPLOYMENT_ENGINEER_GUIDE.md" "%INSTALL_DIR%\docs\DEPLOYMENT_ENGINEER_GUIDE.md" >nul
if exist "%DOC_SOURCE_DIR%AROGYA_POS_PITCH_DECK.md" copy /Y "%DOC_SOURCE_DIR%AROGYA_POS_PITCH_DECK.md" "%INSTALL_DIR%\docs\AROGYA_POS_PITCH_DECK.md" >nul
if exist "%DOC_SOURCE_DIR%CLIENT_TROUBLESHOOTING_AND_RESOLUTION_GUIDE.md" copy /Y "%DOC_SOURCE_DIR%CLIENT_TROUBLESHOOTING_AND_RESOLUTION_GUIDE.md" "%INSTALL_DIR%\docs\CLIENT_TROUBLESHOOTING_AND_RESOLUTION_GUIDE.md" >nul
if exist "%DOC_SOURCE_DIR%README.md" copy /Y "%DOC_SOURCE_DIR%README.md" "%INSTALL_DIR%\docs\README.md" >nul
if exist "%DOC_SOURCE_DIR%README_UPDATER.md" (
    copy /Y "%DOC_SOURCE_DIR%README_UPDATER.md" "%INSTALL_DIR%\docs\README_UPDATER.md" >nul
) else if exist "%DEPLOY_DIR%README_UPDATER.md" (
    copy /Y "%DEPLOY_DIR%README_UPDATER.md" "%INSTALL_DIR%\docs\README_UPDATER.md" >nul
)
if exist "%DOC_SOURCE_DIR%README_BACKUP_GUIDE.md" (
    copy /Y "%DOC_SOURCE_DIR%README_BACKUP_GUIDE.md" "%INSTALL_DIR%\docs\README_BACKUP_GUIDE.md" >nul
) else if exist "%DEPLOY_DIR%README_BACKUP_GUIDE.md" (
    copy /Y "%DEPLOY_DIR%README_BACKUP_GUIDE.md" "%INSTALL_DIR%\docs\README_BACKUP_GUIDE.md" >nul
)

if exist "%ASSET_SOURCE_DIR%arogyapos_icon.png" (
    if not exist "%INSTALL_DIR%\assets" mkdir "%INSTALL_DIR%\assets"
    copy /Y "%ASSET_SOURCE_DIR%arogyapos_icon.png" "%INSTALL_DIR%\assets\arogyapos_icon.png" >nul
)

set "VBS_RUNNER=%INSTALL_DIR%\run_silent.vbs"
(
echo Set WshShell = CreateObject("WScript.Shell"^)
echo WshShell.Run chr(34^) ^& "%INSTALL_DIR%\start.bat" ^& chr(34^), 0
echo Set WshShell = Nothing
) > "%VBS_RUNNER%"

powershell -NoProfile -Command "$s=(New-Object -COM WScript.Shell).CreateShortcut('%DESKTOP_DIR%\ArogyaPOS.lnk');$s.TargetPath='wscript.exe';$s.Arguments='\"%VBS_RUNNER%\"';$s.WorkingDirectory='%INSTALL_DIR%';$s.Description='Start ArogyaPOS';$s.Save()"
powershell -NoProfile -Command "$s=(New-Object -COM WScript.Shell).CreateShortcut('%DESKTOP_DIR%\Update ArogyaPOS.lnk');$s.TargetPath='%INSTALL_DIR%\update_arogya.bat';$s.WorkingDirectory='%INSTALL_DIR%';$s.Description='Update ArogyaPOS';$s.Save()"

echo Installation complete.
echo.
echo Desktop shortcuts created:
echo   %DESKTOP_DIR%\ArogyaPOS.lnk
echo   %DESKTOP_DIR%\Update ArogyaPOS.lnk
echo.
echo Important:
echo - Existing config.properties was preserved if already present.
echo - Existing database is not touched by this installer.
echo - On the first launch for a new site, ArogyaPOS will import the bundled medicine master and HSN master into the local database.
echo - That first launch can take longer than normal. Do not force-close the app during the initial preload.
echo - For updates, copy ArogyaPOS_update.jar into %INSTALL_DIR% and run "Update ArogyaPOS".
pause
exit /b 0

:resolveJar
if exist "%BUNDLE_DIR%ArogyaPOS.jar" (
    set "APP_JAR_SRC=%BUNDLE_DIR%ArogyaPOS.jar"
    goto :eof
)
if exist "%BUNDLE_DIR%target\pos-1.0-SNAPSHOT.jar" (
    set "APP_JAR_SRC=%BUNDLE_DIR%target\pos-1.0-SNAPSHOT.jar"
    goto :eof
)
if exist "%SCRIPT_DIR%ArogyaPOS.jar" (
    set "APP_JAR_SRC=%SCRIPT_DIR%ArogyaPOS.jar"
    goto :eof
)
goto :eof
