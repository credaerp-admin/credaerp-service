#!/bin/bash
# macOS Desktop Launcher Installer for ArogyaPOS

APP_NAME="ArogyaPOS"
DESKTOP_DIR="$HOME/Desktop"
# Get the absolute path to the project root (one level up from scripts/)
APP_DIR="$(cd "$(dirname "$0")/.." && pwd)"
ICON_PATH="$APP_DIR/assets/arogyapos_icon.png"

echo "==================================================="
echo "        AROGYAPOS DESKTOP INSTALLER (MAC)"
echo "==================================================="
echo ""

# 1. Create the .command file on Desktop
LAUNCHER_PATH="$DESKTOP_DIR/$APP_NAME.command"

echo "Creating launcher at: $LAUNCHER_PATH"

cat <<EOF > "$LAUNCHER_PATH"
#!/bin/bash
# Start ArogyaPOS from the deployment directory
cd "$APP_DIR"
./start.sh
EOF

# 2. Make it executable
chmod +x "$LAUNCHER_PATH"

# 3. Add a nice icon (Informative for now, as direct icon piping is complex)
echo ""
echo "---------------------------------------------------"
echo "INSTALLATION SUCCESSFUL!"
echo "---------------------------------------------------"
echo "The '$APP_NAME.command' icon is now on your Desktop."
echo "Double-click it anytime to start the pharmacy POS."
echo ""
echo "TIP: You can manually change the icon by copying '$ICON_PATH'"
echo "and pasting it into 'Get Info' (Cmd+I) of the launcher."
echo "==================================================="
