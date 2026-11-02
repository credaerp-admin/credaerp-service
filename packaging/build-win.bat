@echo off
setlocal

cd /d "%~dp0\.."

echo === Building CredaERP for Windows ===

if "%PRODUCT_PROFILE%"=="" set PRODUCT_PROFILE=CREDERP
if /I "%PRODUCT_PROFILE%"=="CREDARX" set APP_NAME=CredaRx
if /I "%PRODUCT_PROFILE%"=="CREDARetail" set APP_NAME=CredaRetail
if /I "%PRODUCT_PROFILE%"=="CREDERP" set APP_NAME=CredaERP
if "%APP_NAME%"=="" set APP_NAME=CredaERP
set MAIN_CLASS=com.saitech.pos.Launcher
rem jdk.charsets is required by ZXing (it probes EUC_JP while initializing QR encoding).
set MODULES=java.base,java.management,java.naming,java.net.http,java.prefs,java.scripting,java.security.jgss,java.security.sasl,java.sql,jdk.jfr,jdk.unsupported,jdk.unsupported.desktop,java.desktop,java.logging,jdk.crypto.ec,jdk.charsets,java.xml
set OUTPUT_DIR=packaging\output\win
if "%APP_ICON%"=="" set APP_ICON=assets\%APP_NAME%_icon.ico
if not exist "%APP_ICON%" if /I not "%APP_NAME%"=="CredaERP" set APP_ICON=assets\credaerp_icon.ico

if not exist "%APP_ICON%" (
    echo ERROR: Windows icon was not found at %APP_ICON% for %APP_NAME%.
    exit /b 1
)

if "%JAVA_HOME%"=="" (
    echo JAVA_HOME is not set. Please set it to your JDK 25 directory.
    exit /b 1
)
set "JAVA_MAJOR="
for /f "tokens=3" %%v in ('"%JAVA_HOME%\bin\java.exe" -version 2^>^&1') do if not defined JAVA_MAJOR set "JAVA_MAJOR=%%~v"
if not "%JAVA_MAJOR:~0,3%"=="25." (
    echo ERROR: JDK 25 is required for packaging. JAVA_HOME is: %JAVA_HOME%
    exit /b 1
)

echo Resolving project version...
set "PROJECT_VERSION="
for /f "usebackq delims=" %%v in (`mvn help:evaluate -Dexpression^=project.version -q -DforceStdout 2^>nul`) do set PROJECT_VERSION=%%v

if "%PROJECT_VERSION%"=="" (
    echo ERROR: Could not resolve project version from Maven.
    exit /b 1
)
echo Detected project version: %PROJECT_VERSION%

if "%APP_VERSION%"=="" set APP_VERSION=%PROJECT_VERSION%
if "%FAT_JAR%"=="" set FAT_JAR=credaerp-%PROJECT_VERSION%.jar
echo Main JAR: %FAT_JAR%

echo Packaging Maven project...
call mvn clean package -DskipTests
if errorlevel 1 (
    echo Maven build failed!
    exit /b %errorlevel%
)

echo Verifying required application classes in %FAT_JAR%...
set JAR_CONTENT=%TEMP%\credaerp-jar-content-%RANDOM%.txt
"%JAVA_HOME%\bin\jar.exe" tf "target\%FAT_JAR%" > "%JAR_CONTENT%"
findstr /x /c:"com/saitech/pos/util/QueryResultCache.class" "%JAR_CONTENT%" >nul || (echo ERROR: %FAT_JAR% is missing QueryResultCache.class. & del "%JAR_CONTENT%" & exit /b 1)
findstr /x /c:"com/saitech/pos/util/QueryResultCache$CacheEntry.class" "%JAR_CONTENT%" >nul || (echo ERROR: %FAT_JAR% is missing QueryResultCache$CacheEntry.class. & del "%JAR_CONTENT%" & exit /b 1)
findstr /x /c:"com/saitech/pos/util/CacheStats.class" "%JAR_CONTENT%" >nul || (echo ERROR: %FAT_JAR% is missing CacheStats.class. & del "%JAR_CONTENT%" & exit /b 1)
del "%JAR_CONTENT%"

echo Cleaning output directory...
if exist "%OUTPUT_DIR%" rmdir /s /q "%OUTPUT_DIR%"
mkdir "%OUTPUT_DIR%"

echo Generating custom JRE with jlink...
"%JAVA_HOME%\bin\jlink" --no-header-files --no-man-pages --compress=zip-6 --add-modules %MODULES% --output "%OUTPUT_DIR%\custom-jre"
if errorlevel 1 (
    echo jlink failed!
    exit /b %errorlevel%
)

"%OUTPUT_DIR%\custom-jre\bin\java.exe" --list-modules | findstr /b /c:"jdk.charsets@" >nul
if errorlevel 1 (
    echo ERROR: The bundled runtime is missing jdk.charsets, required for QR code generation.
    exit /b 1
)

echo Running jpackage...
set JPACKAGE_TEMP=%RUNNER_TEMP%\credaerp-jpackage
if "%JPACKAGE_TEMP%"=="\credaerp-jpackage" set JPACKAGE_TEMP=%TEMP%\credaerp-jpackage
if exist "%JPACKAGE_TEMP%" rmdir /s /q "%JPACKAGE_TEMP%"
mkdir "%JPACKAGE_TEMP%"
"%JAVA_HOME%\bin\jpackage" --type exe --dest "%OUTPUT_DIR%" --temp "%JPACKAGE_TEMP%" --verbose --name "%APP_NAME%" --icon "%APP_ICON%" --input target --main-jar "%FAT_JAR%" --main-class "%MAIN_CLASS%" --runtime-image "%OUTPUT_DIR%\custom-jre" --app-content "reset-admin.bat" --app-content "recover-license.bat" --app-version "%APP_VERSION%" --java-options "-XX:+UseZGC" --java-options "-XX:+ZGenerational" --java-options "-Xmx1G" --java-options "-Dcreda.product=%PRODUCT_PROFILE%" --java-options "--enable-native-access=ALL-UNNAMED" --java-options "-Dprism.order=d3d,sw" --java-options "-Dprism.forceGPU=true" --java-options "-Dprism.text=t2k" --java-options "-Dprism.lcdtext=true" --java-options "-Dprism.allowhidpi=true" --win-dir-chooser --win-shortcut --win-menu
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
echo   Both scripts use the bundled Java runtime. PostgreSQL must be installed separately.
echo.

echo === Build Complete! ===
echo Application Installer available at: %OUTPUT_DIR%
endlocal
