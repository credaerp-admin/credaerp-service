#!/bin/bash

# Utility to extract Medicine Database from "India Drug Index" APK
# Usage: ./extract_drug_index.sh path/to/app.apk

APK_PATH=$1

if [ -z "$APK_PATH" ]; then
    echo "Usage: ./extract_drug_index.sh <path_to_apk_file>"
    exit 1
fi

if [ ! -f "$APK_PATH" ]; then
    echo "Error: APK file not found at $APK_PATH"
    exit 1
fi

echo "Extracting database from APK..."

# Unzip the APK into a temp directory
TEMP_DIR="temp_apk_extract"
mkdir -p "$TEMP_DIR"
unzip -q "$APK_PATH" -d "$TEMP_DIR"

# Common paths for SQLite databases in Android apps
# 1. assets/
# 2. res/raw/
DB_FILE=$(find "$TEMP_DIR" -name "*.db" -o -name "*.sqlite" | head -n 1)

if [ -z "$DB_FILE" ]; then
    echo "Error: No database file (.db or .sqlite) found inside the APK."
    rm -rf "$TEMP_DIR"
    exit 1
fi

OUTPUT_DB="india_drug_index_extracted.db"
cp "$DB_FILE" "$OUTPUT_DB"

echo "Success! Extracted database to: $OUTPUT_DB"
echo "You can now use a SQLite browser or script to export this to CSV for Bulk Import."

# Cleanup
rm -rf "$TEMP_DIR"
