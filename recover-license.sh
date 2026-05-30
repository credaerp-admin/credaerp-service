#!/bin/bash
echo "========================================"
echo "   Tillio Emergency License Recovery"
echo "========================================"
echo ""
echo "NOTE: This tool will re-inject or activate a license key directly in the database."
echo ""

# Ensure we're in the script's directory
cd "$(dirname "$0")"

if [ ! -f "pom.xml" ]; then
    echo "This script must only be run from the engineering workspace."
    exit 1
else
    CP="target/test-classes:target/classes:target/dependency/*:lib/*"
fi
java -cp $CP com.saitech.pos.util.tools.LicenseRecoveryTool

echo ""
read -p "Press enter to exit..."
