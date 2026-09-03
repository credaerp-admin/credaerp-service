@echo off
setlocal

cd /d "%~dp0\.."

echo === Building CredaERP for Windows ===

set APP_NAME=CredaERP
set MAIN_CLASS=com.saitech.pos.Launcher
for /f "usebackq delims=" %%v in (`mvn help:evaluate -Dexpression=project.version -q -DforceStdout`) do set PROJECT_VERSION=%%v
if "%APP_VERSION%"=="" set APP_VERSION=%PROJECT_VERSION%
if "%FAT_JAR%"=="" set FAT_JAR=pos-%PROJECT_VERSION%.jar
set MODULES=java.base,java.management,java.naming,java.net.http,java.prefs,java.scripting,java.security.jgss,java.security.sasl,java.sql,jdk.jfr,jdk.unsupported,jdk.unsupported.desktop,java.desktop,java.logging,jdk.crypto.ec,java.xml
set OUTPUT_DIR=packaging\output\win

if "%JAVA_HOME%"=="" (
    echo JAVA_HOME is not set. Please set it to your JDK 25 directory.
    exit /b 1
)

echo Packaging Maven project...
call mvn clean package -DskipTests
if errorlevel 1 (
    echo Maven build failed!
    exit /b %errorlevel%
)

echo Cleaning output directory...
if exist "%OUTPUT_DIR%" rmdir /s /q "%OUTPUT_DIR%"
mkdir "%OUTPUT_DIR%"

echo Generating custom JRE with jlink...
"%JAVA_HOME%\bin\jlink" --no-header-files --no-man-pages --compress=zip-6 --add-modules %MODULES% --output "%OUTPUT_DIR%\custom-jre"
if errorlevel 1 (
    echo jlink failed!
    exit /b %errorlevel%
)

echo Running jpackage...
"%JAVA_HOME%\bin\jpackage" --type exe --dest "%OUTPUT_DIR%" --name "%APP_NAME%" --input target --main-jar "%FAT_JAR%" --main-class "%MAIN_CLASS%" --runtime-image "%OUTPUT_DIR%\custom-jre" --app-version "%APP_VERSION%" --java-options "-XX:+UseZGC" --java-options "-XX:+ZGenerational" --java-options "-Xmx1G" --java-options "--enable-native-access=ALL-UNNAMED" --win-dir-chooser --win-shortcut --win-menu
if errorlevel 1 (
    echo jpackage failed!
    exit /b %errorlevel%
)

echo Copying support tools (reset-admin, recover-license)...
set APP_INSTALL_DIR="%OUTPUT_DIR%\%APP_NAME%"
if not exist %APP_INSTALL_DIR% set APP_INSTALL_DIR="%OUTPUT_DIR%"
copy /Y "reset-admin.bat" "%OUTPUT_DIR%\reset-admin.bat"
copy /Y "recover-license.bat" "%OUTPUT_DIR%\recover-license.bat"
echo.
echo [Support Tools Included]
echo   reset-admin.bat    - Run this to reset the admin password on client machines.
echo   recover-license.bat- Run this to re-activate a license on client machines.
echo   Both scripts use the bundled Java runtime. No Java installation required.
echo.

echo === Build Complete! ===
echo Application Installer available at: %OUTPUT_DIR%
endlocal
