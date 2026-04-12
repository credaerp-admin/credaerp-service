#!/bin/bash

# ArogyaPOS macOS Installation Script
# This script sets up ArogyaPOS as a proper macOS application

set -e

echo "=================================================="
echo "ArogyaPOS - macOS Installation Setup"
echo "=================================================="
echo ""

# Colors
GREEN='\033[0;32m'
BLUE='\033[0;34m'
YELLOW='\033[1;33m'
RED='\033[0;31m'
NC='\033[0m'

# Paths
PROJECT_DIR="/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS"
APP_NAME="ArogyaPOS"
BUNDLE_NAME="${APP_NAME}.app"
BUILD_DIR="$PROJECT_DIR/build/macos"
APP_DIR="$BUILD_DIR/$BUNDLE_NAME"

# Step 1: Build the project
echo -e "${BLUE}Step 1: Building ArogyaPOS...${NC}"
cd "$PROJECT_DIR"

if command -v mvn &> /dev/null; then
    echo "Building with Maven..."
    mvn clean package -DskipTests > /dev/null 2>&1 || {
        echo -e "${RED}❌ Maven build failed${NC}"
        exit 1
    }
    echo -e "${GREEN}✅ Build successful${NC}"
else
    echo -e "${YELLOW}⚠️  Maven not found. Assuming JAR already exists.${NC}"
    if [ ! -f "$PROJECT_DIR/target/pos-1.0-SNAPSHOT.jar" ]; then
        echo -e "${RED}❌ JAR file not found. Please build first.${NC}"
        exit 1
    fi
fi

echo ""

# Step 2: Create app bundle
echo -e "${BLUE}Step 2: Creating app bundle...${NC}"
bash "$PROJECT_DIR/macos/create-app-bundle.sh"

echo ""

# Step 3: Ask user where to install
echo -e "${BLUE}Step 3: Installing application...${NC}"
echo ""
echo "Choose installation option:"
echo "1) Applications folder (recommended)"
echo "2) Desktop + Applications folder"
echo "3) Custom location"
echo ""

read -p "Enter choice (1-3): " choice

case $choice in
    1)
        echo "Installing to Applications folder..."
        if [ -d ~/Applications/"$BUNDLE_NAME" ]; then
            rm -rf ~/Applications/"$BUNDLE_NAME"
        fi
        cp -r "$APP_DIR" ~/Applications/
        echo -e "${GREEN}✅ Installed to: ~/Applications/$BUNDLE_NAME${NC}"
        INSTALLED_PATH=~/Applications/"$BUNDLE_NAME"
        ;;
    2)
        echo "Installing to Applications folder..."
        if [ -d ~/Applications/"$BUNDLE_NAME" ]; then
            rm -rf ~/Applications/"$BUNDLE_NAME"
        fi
        cp -r "$APP_DIR" ~/Applications/

        echo "Creating Desktop link..."
        if [ -L ~/Desktop/"$APP_NAME" ]; then
            rm ~/Desktop/"$APP_NAME"
        fi
        ln -s ~/Applications/"$BUNDLE_NAME" ~/Desktop/"$APP_NAME"

        echo -e "${GREEN}✅ Installed to: ~/Applications/$BUNDLE_NAME${NC}"
        echo -e "${GREEN}✅ Desktop link created${NC}"
        INSTALLED_PATH=~/Applications/"$BUNDLE_NAME"
        ;;
    3)
        read -p "Enter custom installation path (e.g., /opt/arogya): " custom_path
        custom_path="${custom_path%/}"  # Remove trailing slash
        mkdir -p "$custom_path"

        if [ -d "$custom_path/$BUNDLE_NAME" ]; then
            rm -rf "$custom_path/$BUNDLE_NAME"
        fi

        cp -r "$APP_DIR" "$custom_path/"
        echo -e "${GREEN}✅ Installed to: $custom_path/$BUNDLE_NAME${NC}"
        INSTALLED_PATH="$custom_path/$BUNDLE_NAME"
        ;;
    *)
        echo -e "${RED}❌ Invalid choice${NC}"
        exit 1
        ;;
esac

echo ""

# Step 4: Test launch
echo -e "${BLUE}Step 4: Testing application...${NC}"

if [ -x "$INSTALLED_PATH/Contents/MacOS/$APP_NAME" ]; then
    echo -e "${GREEN}✅ Application launcher is executable${NC}"
else
    echo -e "${YELLOW}⚠️  Making launcher executable...${NC}"
    chmod +x "$INSTALLED_PATH/Contents/MacOS/$APP_NAME"
fi

# Register with macOS (make it appear in Spotlight)
if command -v mdimport &> /dev/null; then
    echo "Registering with macOS Spotlight..."
    mdimport "$INSTALLED_PATH" 2>/dev/null || true
fi

echo ""

# Step 5: Create launch helper script
echo -e "${BLUE}Step 5: Creating launch helper...${NC}"

LAUNCH_SCRIPT="$HOME/.arogya-launcher.sh"
cat > "$LAUNCH_SCRIPT" << EOF
#!/bin/bash
# ArogyaPOS Launcher
open "$INSTALLED_PATH"
EOF

chmod +x "$LAUNCH_SCRIPT"

# Create an alias in shell profile
SHELL_PROFILE="$HOME/.zshrc"
if [ ! -f "$SHELL_PROFILE" ]; then
    SHELL_PROFILE="$HOME/.bash_profile"
fi

# Check if alias already exists
if ! grep -q "alias arogya=" "$SHELL_PROFILE" 2>/dev/null; then
    echo "" >> "$SHELL_PROFILE"
    echo "# ArogyaPOS launcher" >> "$SHELL_PROFILE"
    echo "alias arogya='$LAUNCH_SCRIPT'" >> "$SHELL_PROFILE"
fi

echo ""

# Summary
echo "=================================================="
echo -e "${GREEN}✅ Installation Complete!${NC}"
echo "=================================================="
echo ""
echo -e "${BLUE}How to launch ArogyaPOS:${NC}"
echo ""
echo "Option 1: Double-click from Applications folder"
echo "   📁 Open Finder → Applications → ArogyaPOS"
echo ""

if [ "$choice" = "2" ]; then
    echo "Option 2: Double-click from Desktop"
    echo "   🖥️  Look for ArogyaPOS icon on Desktop"
    echo ""
fi

echo "Option 3: From Terminal"
echo "   Terminal: arogya"
echo "   Or: open -a ArogyaPOS"
echo ""

echo "Option 4: Using Spotlight"
echo "   ⌘ + Space, then type 'ArogyaPOS'"
echo ""

echo -e "${YELLOW}First Launch Note:${NC}"
echo "On first launch, you may see a security prompt."
echo "Click 'Open' to allow the application to run."
echo ""

echo -e "${BLUE}Installed Location:${NC}"
echo "   $INSTALLED_PATH"
echo ""

echo "=================================================="
echo ""

