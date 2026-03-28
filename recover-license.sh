#!/bin/bash
echo "========================================"
echo "   ArogyaPOS Emergency License Recovery"
echo "========================================"
echo ""
echo "NOTE: This tool will re-inject or activate a license key directly in the database."
echo ""

# Ensure we're in the script's directory
cd "$(dirname "$0")"

if [ -f "ArogyaPOS.jar" ]; then
    CP="ArogyaPOS.jar"
else
    CP="target/classes:target/dependency/*:lib/*"
fi
java -cp $CP com.saitech.pos.util.tools.LicenseRecoveryTool

echo ""
read -p "Press enter to exit..."
