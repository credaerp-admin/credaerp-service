#!/bin/bash
echo "========================================"
echo "   Tillio Emergency Admin Recovery"
echo "========================================"
echo ""
echo "NOTE: This tool will reset the administrator password directly in the database."
echo "Close the application before running this tool."
echo ""

# Ensure we're in the script's directory
cd "$(dirname "$0")"

if [ ! -f "pom.xml" ]; then
    echo "This script must only be run from the engineering workspace."
    exit 1
else
    CP="target/test-classes:target/classes:target/dependency/*:lib/*"
fi
java -cp $CP com.saitech.pos.util.tools.AdminResetTool

echo ""
read -p "Press enter to exit..."
