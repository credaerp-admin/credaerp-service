#!/bin/bash

# Ensure ArogyaPOS directory exists in user home
APP_DIR="$HOME/ArogyaPOS"
mkdir -p "$APP_DIR"
MARKER_FILE="$APP_DIR/.setup_complete"
CONFIG_FILE="$APP_DIR/config.properties"

# Ensure external config exists (do not overwrite).
# The app loads ~/ArogyaPOS/config.properties before the internal resource config.
if [ ! -f "$CONFIG_FILE" ]; then
    # Prefer copying the shipped template from the install folder (same dir as this script).
    SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
    if [ -f "$SCRIPT_DIR/config.template.properties" ]; then
        cp "$SCRIPT_DIR/config.template.properties" "$CONFIG_FILE"
    else
        cat > "$CONFIG_FILE" <<'EOF'
# ArogyaPOS External Configuration
# Location: ~/ArogyaPOS/config.properties
#
# IMPORTANT: Set db.password to the client machine's PostgreSQL password.

db.url=jdbc:postgresql://localhost:5432/pos_db
db.user=postgres
db.password=
db.pool.maxSize=10
db.pool.minIdle=2
db.pool.connectionTimeout=30000
db.pool.idleTimeout=600000
db.pool.maxLifetime=1800000

app.name=ArogyaPOS
EOF
    fi
    chmod 600 "$CONFIG_FILE" 2>/dev/null || true
fi

echo "Starting ArogyaPOS..."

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
