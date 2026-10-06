#!/bin/bash
set -e

# Change to the project root directory (parent of the script's directory)
cd "$(dirname "$0")/.."

# Configuration
APP_NAME="CredaERP"
MAIN_CLASS="com.saitech.pos.Launcher"
PROJECT_VERSION="$(mvn help:evaluate -Dexpression=project.version -q -DforceStdout)"
APP_VERSION="${APP_VERSION:-$PROJECT_VERSION}"
FAT_JAR="${FAT_JAR:-pos-${PROJECT_VERSION}.jar}"
# Modules identified by jdeps plus desktop/security extensions for JavaFX/Postgres/HTTPS
MODULES="java.base,java.management,java.naming,java.net.http,java.prefs,java.scripting,java.security.jgss,java.security.sasl,java.sql,jdk.jfr,jdk.unsupported,jdk.unsupported.desktop,java.desktop,java.logging,jdk.crypto.ec,java.xml"
OUTPUT_DIR="packaging/output/mac"
POSTGRES_DIR="${POSTGRES_DIR:-packaging/postgres/macos/pgsql}"

echo "=== Building CredaERP for macOS ==="

# Ensure JAVA_HOME is set
if [ -z "$JAVA_HOME" ]; then
    # Auto-detect on macOS; prefers Java 21 LTS
    if /usr/libexec/java_home -v 21 &>/dev/null; then
        export JAVA_HOME=$(/usr/libexec/java_home -v 21)
    elif /usr/libexec/java_home -v 17 &>/dev/null; then
        export JAVA_HOME=$(/usr/libexec/java_home -v 17)
    elif /usr/libexec/java_home &>/dev/null; then
        export JAVA_HOME=$(/usr/libexec/java_home)
    else
        echo "ERROR: JAVA_HOME is not set and could not be auto-detected."
        exit 1
    fi
    echo "Auto-detected JAVA_HOME: $JAVA_HOME"
fi

if [ ! -x "$POSTGRES_DIR/bin/pg_ctl" ]; then
    echo "ERROR: Bundled PostgreSQL was not found at $POSTGRES_DIR."
    echo "Install PostgreSQL 17 for this macOS architecture and copy it into that directory before packaging."
    exit 1
fi

# 1. Clean and build the fat jar
echo "Packaging Maven project..."
mvn clean package -DskipTests

# 2. Clean previous build artifacts
echo "Cleaning output directory..."
rm -rf "$OUTPUT_DIR"
mkdir -p "$OUTPUT_DIR/app-image"

# 3. Create Custom JRE via jlink
echo "Generating custom JRE with jlink..."
$JAVA_HOME/bin/jlink \
  --no-header-files \
  --no-man-pages \
  --compress=zip-6 \
  --add-modules "$MODULES" \
  --output "$OUTPUT_DIR/custom-jre"

# 4. Generate native app image and dmg with jpackage
echo "Running jpackage..."
$JAVA_HOME/bin/jpackage \
  --type dmg \
  --dest "$OUTPUT_DIR" \
  --name "$APP_NAME" \
  --input target \
  --main-jar "$FAT_JAR" \
  --main-class "$MAIN_CLASS" \
  --runtime-image "$OUTPUT_DIR/custom-jre" \
  --app-content "$POSTGRES_DIR" \
  --app-version "$APP_VERSION" \
  --java-options "-XX:+UseZGC" \
  --java-options "-XX:+ZGenerational" \
  --java-options "-Xmx1G" \
  --java-options "--enable-native-access=ALL-UNNAMED" \
  --icon assets/arogyapos_icon.icns

# 5. Copy support tools into the output directory
echo "Copying support tools (reset-admin, recover-license)..."
cp -f "reset-admin.sh" "$OUTPUT_DIR/reset-admin.sh"
cp -f "recover-license.sh" "$OUTPUT_DIR/recover-license.sh"
chmod +x "$OUTPUT_DIR/reset-admin.sh"
chmod +x "$OUTPUT_DIR/recover-license.sh"

echo ""
echo "[Support Tools Included in Output]"
echo "  reset-admin.sh     - Run on client Mac to reset the admin password."
echo "  recover-license.sh - Run on client Mac to re-activate a license."
echo "  Both scripts use the bundled Java runtime. No Java installation required."
echo ""

echo "=== Build Complete ==="
echo "Application DMG available at: $OUTPUT_DIR"
