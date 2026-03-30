#!/bin/bash

# Ensure ArogyaPOS directory exists in user home
APP_DIR="$HOME/ArogyaPOS"
mkdir -p "$APP_DIR"
MARKER_FILE="$APP_DIR/.setup_complete"

if [ ! -f "$MARKER_FILE" ]; then
    echo "==================================================="
    echo "        AROGYAPOS 1-MINUTE CLIENT SETUP"
    echo "==================================================="
    echo ""

    # 1. Ask for Pharmacy Name
    read -p "Enter Pharmacy Name (e.g. Apollo Pharmacy): " PHARM_NAME

    # 2. Generate Username by removing spaces and converting to lowercase
    USERNAME=$(echo "$PHARM_NAME" | tr -d ' ' | tr '[:upper:]' '[:lower:]')
    USERNAME="admin_$USERNAME"

    # 3. Generate Random 8-character Password
    PASSWORD=$(LC_ALL=C tr -dc 'A-Za-z0-9!@#' </dev/urandom | head -c 8)

    # 4. Write credentials to first_boot.properties
    BOOT_FILE="$APP_DIR/first_boot.properties"
    echo "admin.user=$USERNAME" > "$BOOT_FILE"
    echo "admin.password=$PASSWORD" >> "$BOOT_FILE"

    echo ""
    echo "==================================================="
    echo "                 SETUP COMPLETE"
    echo "==================================================="
    echo "Please copy these credentials. They will be "
    echo "permanently deleted from memory after first boot!"
    echo ""
    echo "Username: $USERNAME"
    echo "Password: $PASSWORD"
    echo ""
    echo "==================================================="
    read -p "Press Enter to launch ArogyaPOS and initialize..."
    
    # Mark setup as complete so this prompt never shows again
    touch "$MARKER_FILE"
else
    echo "Starting ArogyaPOS..."
fi

# Launch the Application
if [ -f "ArogyaPOS.jar" ]; then
    java -Xms256m -Xmx1024m -XX:+UseG1GC -jar ArogyaPOS.jar
elif [ -f "target/pos-1.0-SNAPSHOT.jar" ]; then
    cp "target/pos-1.0-SNAPSHOT.jar" "ArogyaPOS.jar"
    java -Xms256m -Xmx1024m -XX:+UseG1GC -jar ArogyaPOS.jar
else
    echo "[ERROR] ArogyaPOS.jar not found!"
    echo "Please ensure the application file is in the same folder as this launcher."
fi
