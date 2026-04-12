#!/bin/bash

# ArogyaPOS macOS Application Bundle Creator
# This script creates a proper macOS .app bundle for easy launching

set -e

echo "=================================================="
echo "ArogyaPOS - macOS App Bundle Creator"
echo "=================================================="

# Paths
PROJECT_DIR="/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS"
APP_NAME="ArogyaPOS"
BUNDLE_NAME="${APP_NAME}.app"
BUILD_DIR="$PROJECT_DIR/build/macos"
APP_DIR="$BUILD_DIR/$BUNDLE_NAME"
CONTENTS_DIR="$APP_DIR/Contents"
MACOS_DIR="$CONTENTS_DIR/MacOS"
RESOURCES_DIR="$CONTENTS_DIR/Resources"
JAR_SOURCE="$PROJECT_DIR/target/pos-1.0-SNAPSHOT.jar"
ICON_SOURCE="$PROJECT_DIR/assets/arogyapos_icon.png"

# Colors for output
GREEN='\033[0;32m'
BLUE='\033[0;34m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

# Check if JAR file exists
if [ ! -f "$JAR_SOURCE" ]; then
    echo -e "${YELLOW}⚠️  JAR file not found: $JAR_SOURCE${NC}"
    echo "Please build the project first: mvn clean package"
    exit 1
fi

# Create directory structure
echo -e "${BLUE}Creating app bundle structure...${NC}"
rm -rf "$APP_DIR"
mkdir -p "$MACOS_DIR"
mkdir -p "$RESOURCES_DIR"

# Copy JAR file
echo -e "${BLUE}Copying application JAR...${NC}"
cp "$JAR_SOURCE" "$RESOURCES_DIR/ArogyaPOS.jar"

# Create launcher script
echo -e "${BLUE}Creating launcher script...${NC}"
cat > "$MACOS_DIR/$APP_NAME" << 'EOF'
#!/bin/bash

# ArogyaPOS macOS Launcher Script
# This script launches the ArogyaPOS application

# Get the directory where this script is located
SCRIPT_DIR="$( cd "$( dirname "${BASH_SOURCE[0]}" )" && pwd )"
APP_DIR="$SCRIPT_DIR/.."
RESOURCES_DIR="$APP_DIR/Resources"
JAR_FILE="$RESOURCES_DIR/ArogyaPOS.jar"

# Java options
JAVA_OPTS="-Xmx1024m -Xms512m"

# Check if Java is available
if ! command -v java &> /dev/null; then
    osascript -e 'tell app "System Events" to display dialog "Java Runtime is not installed.\n\nPlease install Java to run ArogyaPOS." buttons {"OK"} default button 1'
    exit 1
fi

# Check if JAR file exists
if [ ! -f "$JAR_FILE" ]; then
    osascript -e 'tell app "System Events" to display dialog "Application file not found:\n'"$JAR_FILE"'\n\nPlease reinstall ArogyaPOS." buttons {"OK"} default button 1'
    exit 1
fi

# Launch the application
exec java $JAVA_OPTS -jar "$JAR_FILE" "$@"
EOF

chmod +x "$MACOS_DIR/$APP_NAME"

# Create Info.plist
echo -e "${BLUE}Creating Info.plist...${NC}"
cat > "$CONTENTS_DIR/Info.plist" << 'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>CFBundleDevelopmentRegion</key>
    <string>en</string>

    <key>CFBundleDisplayName</key>
    <string>ArogyaPOS</string>

    <key>CFBundleExecutable</key>
    <string>ArogyaPOS</string>

    <key>CFBundleIdentifier</key>
    <string>com.saitech.pos.arogya</string>

    <key>CFBundleInfoDictionaryVersion</key>
    <string>6.0</string>

    <key>CFBundleName</key>
    <string>ArogyaPOS Pharmacy</string>

    <key>CFBundlePackageType</key>
    <string>APPL</string>

    <key>CFBundleShortVersionString</key>
    <string>1.0</string>

    <key>CFBundleVersion</key>
    <string>1.0</string>

    <key>CFBundleIconFile</key>
    <string>AppIcon</string>

    <key>NSHighResolutionCapable</key>
    <true/>

    <key>NSHumanReadableCopyright</key>
    <string>Copyright © 2026 Saitech. All rights reserved.</string>

    <key>NSPrincipalClass</key>
    <string>NSApplication</string>

    <key>NSRequiresIPhoneOS</key>
    <false/>

    <key>LSMinimumSystemVersion</key>
    <string>10.13</string>

    <key>NSLocalNetworkUsageDescription</key>
    <string>ArogyaPOS needs to access your local network for database connectivity.</string>

    <key>NSBonjourServices</key>
    <array>
        <string>_http._tcp</string>
    </array>

</dict>
</plist>
EOF

# Convert PNG icon to ICNS format if available
if command -v sips &> /dev/null && [ -f "$ICON_SOURCE" ]; then
    echo -e "${BLUE}Converting icon to macOS format...${NC}"

    # Create iconset directory
    ICONSET_DIR="$RESOURCES_DIR/AppIcon.iconset"
    mkdir -p "$ICONSET_DIR"

    # Create different icon sizes
    sips -z 16 16 "$ICON_SOURCE" --out "$ICONSET_DIR/icon_16x16.png" > /dev/null 2>&1 || true
    sips -z 32 32 "$ICON_SOURCE" --out "$ICONSET_DIR/icon_16x16@2x.png" > /dev/null 2>&1 || true
    sips -z 32 32 "$ICON_SOURCE" --out "$ICONSET_DIR/icon_32x32.png" > /dev/null 2>&1 || true
    sips -z 64 64 "$ICON_SOURCE" --out "$ICONSET_DIR/icon_32x32@2x.png" > /dev/null 2>&1 || true
    sips -z 128 128 "$ICON_SOURCE" --out "$ICONSET_DIR/icon_128x128.png" > /dev/null 2>&1 || true
    sips -z 256 256 "$ICON_SOURCE" --out "$ICONSET_DIR/icon_128x128@2x.png" > /dev/null 2>&1 || true
    sips -z 256 256 "$ICON_SOURCE" --out "$ICONSET_DIR/icon_256x256.png" > /dev/null 2>&1 || true
    sips -z 512 512 "$ICON_SOURCE" --out "$ICONSET_DIR/icon_256x256@2x.png" > /dev/null 2>&1 || true
    sips -z 512 512 "$ICON_SOURCE" --out "$ICONSET_DIR/icon_512x512.png" > /dev/null 2>&1 || true
    sips -z 1024 1024 "$ICON_SOURCE" --out "$ICONSET_DIR/icon_512x512@2x.png" > /dev/null 2>&1 || true

    # Convert iconset to ICNS
    if command -v iconutil &> /dev/null; then
        iconutil -c icns "$ICONSET_DIR" -o "$RESOURCES_DIR/AppIcon.icns" > /dev/null 2>&1 || true
        rm -rf "$ICONSET_DIR"
    fi
else
    # Fallback: copy PNG as icon
    echo -e "${YELLOW}Note: Converting icon to ICNS format...${NC}"
    cp "$ICON_SOURCE" "$RESOURCES_DIR/AppIcon.png"
fi

# Make the app bundle executable
chmod +x "$APP_DIR"

echo ""
echo -e "${GREEN}✅ App bundle created successfully!${NC}"
echo ""
echo "App Location: $APP_DIR"
echo ""
echo -e "${BLUE}Next steps:${NC}"
echo "1. Copy to Applications folder:"
echo "   cp -r '$APP_DIR' ~/Applications/"
echo ""
echo "2. Or create a symbolic link in Desktop:"
echo "   ln -s '$APP_DIR' ~/Desktop/ArogyaPOS"
echo ""
echo "3. Then launch by double-clicking the app"
echo ""

