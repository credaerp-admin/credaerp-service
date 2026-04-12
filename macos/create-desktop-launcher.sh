#!/bin/bash

# Create Desktop Launcher for ArogyaPOS
# This script creates a convenient launcher on the macOS Desktop

PROJECT_DIR="/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS"
DESKTOP_DIR="$HOME/Desktop"
ICON_SOURCE="$PROJECT_DIR/assets/arogyapos_icon.png"

echo "=================================================="
echo "ArogyaPOS - Desktop Launcher Creator"
echo "=================================================="
echo ""

# Check if the app is installed
if [ ! -d ~/Applications/ArogyaPOS.app ]; then
    echo "⚠️  ArogyaPOS.app not found in Applications folder"
    echo "Please run the install.sh script first:"
    echo "  bash $PROJECT_DIR/macos/install.sh"
    exit 1
fi

# Create a .app folder on desktop that points to Applications
echo "Creating desktop launcher..."

# Create a symbolic link
if [ -L "$DESKTOP_DIR/ArogyaPOS" ]; then
    rm "$DESKTOP_DIR/ArogyaPOS"
fi

ln -s ~/Applications/ArogyaPOS.app "$DESKTOP_DIR/ArogyaPOS"

echo "✅ Desktop launcher created!"
echo ""
echo "You can now:"
echo "  1. See 'ArogyaPOS' icon on your Desktop"
echo "  2. Double-click to launch the application"
echo ""

# Open Desktop to show the new launcher
open "$DESKTOP_DIR"

