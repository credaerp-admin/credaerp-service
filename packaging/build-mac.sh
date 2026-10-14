#!/bin/bash
set -e

# Change to the project root directory (parent of the script's directory).
cd "$(dirname "$0")/.."

PRODUCT_PROFILE="${PRODUCT_PROFILE:-CREDERP}"
case "${PRODUCT_PROFILE}" in
  CREDARX) APP_NAME="${APP_NAME:-CredaRx}"; DEFAULT_ICON="assets/credarx_icon.icns" ;;
  CREDARetail) APP_NAME="${APP_NAME:-CredaRetail}"; DEFAULT_ICON="assets/credaretail_icon.icns" ;;
  *) APP_NAME="${APP_NAME:-CredaERP}"; DEFAULT_ICON="assets/credaerp_icon.icns" ;;
esac
APP_ICON="${APP_ICON:-$DEFAULT_ICON}"
if [ ! -f "$APP_ICON" ] && [ "$APP_NAME" != "CredaERP" ]; then
  echo "WARNING: $APP_ICON not found; using the parent CredaERP icon until the product artwork is supplied."
  APP_ICON="assets/credaerp_icon.icns"
fi
MAIN_CLASS="com.saitech.pos.Launcher"
# jdk.charsets is required by ZXing (it probes EUC_JP while initializing QR encoding).
MODULES="java.base,java.management,java.naming,java.net.http,java.prefs,java.scripting,java.security.jgss,java.security.sasl,java.sql,jdk.jfr,jdk.unsupported,jdk.unsupported.desktop,java.desktop,java.logging,jdk.crypto.ec,jdk.charsets,java.xml"
OUTPUT_DIR="packaging/output/mac"

echo "=== Building CredaERP for macOS ==="

if [ -z "$JAVA_HOME" ]; then
    if /usr/libexec/java_home -v 25 &>/dev/null; then
        export JAVA_HOME=$(/usr/libexec/java_home -v 25)
    else
        echo "ERROR: JDK 25 is required and could not be auto-detected."
        exit 1
    fi
    echo "Auto-detected JAVA_HOME: $JAVA_HOME"
fi

JAVA_MAJOR="$($JAVA_HOME/bin/java -version 2>&1 | sed -n 's/.*version "\([0-9][0-9]*\).*/\1/p' | head -n 1)"
if [ "$JAVA_MAJOR" != "25" ]; then
    echo "ERROR: JDK 25 is required for packaging; found Java ${JAVA_MAJOR:-unknown} at $JAVA_HOME."
    exit 1
fi

PROJECT_VERSION="$(mvn help:evaluate -Dexpression=project.version -q -DforceStdout)"
APP_VERSION="${APP_VERSION:-$PROJECT_VERSION}"
FAT_JAR="${FAT_JAR:-credaerp-${PROJECT_VERSION}.jar}"

echo "Packaging Maven project..."
mvn clean package -DskipTests

echo "Verifying required application classes in ${FAT_JAR}..."
for REQUIRED_CLASS in \
    "com/saitech/pos/util/QueryResultCache.class" \
    "com/saitech/pos/util/QueryResultCache\$CacheEntry.class" \
    "com/saitech/pos/util/CacheStats.class"; do
    if ! jar tf "target/${FAT_JAR}" | grep -Fqx "$REQUIRED_CLASS"; then
        echo "ERROR: ${FAT_JAR} is missing ${REQUIRED_CLASS}. Refusing to package an incomplete installer."
        exit 1
    fi
done

echo "Cleaning output directory..."
rm -rf "$OUTPUT_DIR"
mkdir -p "$OUTPUT_DIR"

echo "Generating custom JRE with jlink..."
"$JAVA_HOME/bin/jlink" \
  --no-header-files \
  --no-man-pages \
  --compress=zip-6 \
  --add-modules "$MODULES" \
  --output "$OUTPUT_DIR/custom-jre"

if ! "$OUTPUT_DIR/custom-jre/bin/java" --list-modules | grep -q '^jdk.charsets@'; then
    echo "ERROR: The bundled runtime is missing jdk.charsets, required for QR code generation."
    exit 1
fi

echo "Running jpackage without bundled PostgreSQL..."
"$JAVA_HOME/bin/jpackage" \
  --type dmg \
  --dest "$OUTPUT_DIR" \
  --name "$APP_NAME" \
  --input target \
  --main-jar "$FAT_JAR" \
  --main-class "$MAIN_CLASS" \
  --runtime-image "$OUTPUT_DIR/custom-jre" \
  --app-version "$APP_VERSION" \
  --java-options "-XX:+UseZGC" \
  --java-options "-XX:+ZGenerational" \
  --java-options "-Xmx1G" \
  --java-options "-Dcreda.product=${PRODUCT_PROFILE}" \
  --java-options "--enable-native-access=ALL-UNNAMED" \
  --icon "$APP_ICON"

if ! find "$OUTPUT_DIR" -maxdepth 1 -name "$APP_NAME*.dmg" -print -quit | grep -q .; then
    echo "ERROR: jpackage completed but no DMG was created in $OUTPUT_DIR."
    exit 1
fi

echo "Copying support tools (reset-admin, recover-license)..."
cp -f "reset-admin.sh" "$OUTPUT_DIR/reset-admin.sh"
cp -f "recover-license.sh" "$OUTPUT_DIR/recover-license.sh"
chmod +x "$OUTPUT_DIR/reset-admin.sh"
chmod +x "$OUTPUT_DIR/recover-license.sh"

echo ""
echo "[Support Tools Included in Output]"
echo "  reset-admin.sh     - Run on client Mac to reset the admin password."
echo "  recover-license.sh - Run on client Mac to re-activate the license."
echo "  PostgreSQL must be installed and running separately on the client machine."
echo ""
echo "=== Build Complete ==="
echo "Application DMG available at: $OUTPUT_DIR"
