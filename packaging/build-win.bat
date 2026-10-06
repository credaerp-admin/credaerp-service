@echo off
setlocal

cd /d "%~dp0\.."

echo === Building CredaERP for Windows ===

set APP_NAME=CredaERP
set MAIN_CLASS=com.saitech.pos.Launcher
set MODULES=java.base,java.management,java.naming,java.net.http,java.prefs,java.scripting,java.security.jgss,java.security.sasl,java.sql,jdk.jfr,jdk.unsupported,jdk.unsupported.desktop,java.desktop,java.logging,jdk.crypto.ec,java.xml
set OUTPUT_DIR=packaging\output\win
set POSTGRES_DIR=packaging\postgres\windows\pgsql
set APP_ICON=assets\credaerp_icon.ico

if not exist "%APP_ICON%" (
    echo ERROR: CredaERP Windows icon was not found at %APP_ICON%.
    exit /b 1
)

if not exist "%POSTGRES_DIR%\bin\pg_ctl.exe" (
    echo ERROR: Bundled PostgreSQL was not found at %POSTGRES_DIR%.
    echo Run the release workflow preparation step or place the PostgreSQL 17 binary ZIP contents there.
    exit /b 1
)

if not exist "%POSTGRES_DIR%\bin\initdb.exe" (
    echo ERROR: Bundled PostgreSQL initdb.exe was not found.
    exit /b 1
)

if not exist "%POSTGRES_DIR%\bin\libpq.dll" (
    echo ERROR: Bundled PostgreSQL libpq.dll was not found beside the PostgreSQL executables.
    echo The Windows PostgreSQL bundle is incomplete and cannot be shipped.
    exit /b 1
)

rem Resolve PostgreSQL DLLs from the bundled directory during the build test.
rem The same directory-first lookup is also configured by PostgresManager at runtime.
set "POSTGRES_BIN=%CD%\%POSTGRES_DIR%\bin"
set "PATH=%POSTGRES_BIN%;%PATH%"
"%POSTGRES_BIN%\initdb.exe" --version >nul 2>&1
if errorlevel 1 (
    echo ERROR: Bundled initdb.exe could not load its PostgreSQL DLL dependencies.
    echo Check the contents of %POSTGRES_DIR%\bin before packaging.
    exit /b 1
)
"%POSTGRES_BIN%\pg_ctl.exe" --version >nul 2>&1
if errorlevel 1 (
    echo ERROR: Bundled pg_ctl.exe could not load its PostgreSQL DLL dependencies.
    exit /b 1
)
"%POSTGRES_BIN%\postgres.exe" --version >nul 2>&1
if errorlevel 1 (
    echo ERROR: Bundled postgres.exe could not load its PostgreSQL DLL dependencies.
    exit /b 1
)

if "%JAVA_HOME%"=="" (
    echo JAVA_HOME is not set. Please set it to your JDK 25 directory.
    exit /b 1
)
"%JAVA_HOME%\bin\java" -version 2>&1 | findstr /r /c:"25\." >nul
if errorlevel 1 (
    echo ERROR: JDK 25 is required for packaging. JAVA_HOME is: %JAVA_HOME%
    exit /b 1
)

echo Resolving project version...
for /f "usebackq delims=" %%v in (`mvn help:evaluate -Dexpression^=project.version -q -DforceStdout 2^>nul`) do set PROJECT_VERSION=%%v

rem Validate that the version looks like X.Y.Z and not a Maven error message
echo %PROJECT_VERSION% | findstr /r "^[0-9][0-9]*\.[0-9]" >nul 2>&1
if errorlevel 1 (
    echo ERROR: Could not resolve project version. Got: %PROJECT_VERSION%
    echo Falling back to reading pom.xml directly...
    for /f "tokens=2 delims=<>" %%v in ('findstr /r "<version>" pom.xml') do (
        echo %%v | findstr /r "^[0-9]" >nul 2>&1
        if not errorlevel 1 (
            set PROJECT_VERSION=%%v
            goto :version_ok
        )
    )
    echo ERROR: Could not determine project version from pom.xml either.
    exit /b 1
)
:version_ok
echo Detected project version: %PROJECT_VERSION%

if "%APP_VERSION%"=="" set APP_VERSION=%PROJECT_VERSION%
if "%FAT_JAR%"=="" set FAT_JAR=pos-%PROJECT_VERSION%.jar
echo Main JAR: %FAT_JAR%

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
set JPACKAGE_TEMP=%RUNNER_TEMP%\credaerp-jpackage
if "%JPACKAGE_TEMP%"=="\credaerp-jpackage" set JPACKAGE_TEMP=%TEMP%\credaerp-jpackage
if exist "%JPACKAGE_TEMP%" rmdir /s /q "%JPACKAGE_TEMP%"
mkdir "%JPACKAGE_TEMP%"
"%JAVA_HOME%\bin\jpackage" --type exe --dest "%OUTPUT_DIR%" --temp "%JPACKAGE_TEMP%" --verbose --name "%APP_NAME%" --icon "%APP_ICON%" --input target --main-jar "%FAT_JAR%" --main-class "%MAIN_CLASS%" --runtime-image "%OUTPUT_DIR%\custom-jre" --app-content "%POSTGRES_DIR%" --app-content "reset-admin.bat" --app-content "recover-license.bat" --app-version "%APP_VERSION%" --java-options "-XX:+UseZGC" --java-options "-XX:+ZGenerational" --java-options "-Xmx1G" --java-options "--enable-native-access=ALL-UNNAMED" --win-dir-chooser --win-shortcut --win-menu
if errorlevel 1 (
    echo jpackage failed!
    exit /b %errorlevel%
)
dir /b "%OUTPUT_DIR%\%APP_NAME%*.exe" >nul 2>&1
if errorlevel 1 (
    echo ERROR: jpackage completed but no %APP_NAME% installer EXE was created in %OUTPUT_DIR%.
    exit /b 1
)

echo [Support Tools Included in Application]
echo   reset-admin.bat     - Run this to reset the admin password on client machines.
echo   recover-license.bat - Run this to re-activate a license on client machines.
echo   Both scripts use the bundled Java runtime. No Java installation required.
echo.

echo === Build Complete! ===
echo Application Installer available at: %OUTPUT_DIR%
endlocal
