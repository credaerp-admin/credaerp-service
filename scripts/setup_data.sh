#!/bin/bash
# setup_data.sh - Lightweight data setup utility for ArogyaPOS

ACTION=$1
FILE_PATH=$2

if [ -z "$ACTION" ]; then
    echo "ArogyaPOS Data Portability Utility"
    echo "---------------------------------"
    echo "Usage: ./setup_data.sh <export|import> [file_path]"
    echo ""
    echo "Example (Export): ./setup_data.sh export my_medicines.csv"
    echo "Example (Import): ./setup_data.sh import my_medicines.csv"
    exit 1
fi

# Locate the application jar (assuming a standard build/deployment structure)
JAR_FILE="target/pos-1.0-SNAPSHOT.jar"

if [ ! -f "$JAR_FILE" ]; then
    # Try alternate location if running from a deployment folder
    JAR_FILE="pos-1.0-SNAPSHOT.jar"
fi

if [ ! -f "$JAR_FILE" ]; then
    echo "Error: Application JAR not found. Ensure you are in the project root or deployment folder."
    exit 1
fi

echo "Executing $ACTION..."
java -cp "$JAR_FILE" com.saitech.pos.util.DataPortabilityUtil "$ACTION" "$FILE_PATH"
