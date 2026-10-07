#!/bin/bash
echo "========================================"
echo "   CredaERP Emergency License Recovery"
echo "========================================"
echo ""
echo "NOTE: This tool will re-inject or activate a license key directly in the database."
echo "IMPORTANT: Close the CredaERP application before running this tool."
echo ""

INSTALL_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if [ -f "$INSTALL_DIR/pom.xml" ]; then
    # ---- Engineering / Development Workspace ----
    echo "[INFO] Running in Engineering/Development Workspace..."
    CP="target/test-classes:target/classes:target/dependency/*:lib/*"
    java -cp "$CP" com.saitech.pos.util.tools.LicenseRecoveryTool
else
    # ---- Packaged Client Installation ----
    echo "[INFO] Running in Packaged/Client Environment..."

    # Detect the bundled Java executable (handles both macOS .app and Linux layouts)
    if [ -f "$INSTALL_DIR/runtime/Contents/Home/bin/java" ]; then
        JAVA_EXEC="$INSTALL_DIR/runtime/Contents/Home/bin/java"
        APP_JARS="$INSTALL_DIR/app/*"
    elif [ -f "$INSTALL_DIR/Contents/runtime/Contents/Home/bin/java" ]; then
        JAVA_EXEC="$INSTALL_DIR/Contents/runtime/Contents/Home/bin/java"
        APP_JARS="$INSTALL_DIR/Contents/Java/*"
    elif [ -f "$INSTALL_DIR/runtime/bin/java" ]; then
        JAVA_EXEC="$INSTALL_DIR/runtime/bin/java"
        APP_JARS="$INSTALL_DIR/app/*"
    else
        echo "[WARN] Bundled Java not found — falling back to system Java."
        JAVA_EXEC="java"
        APP_JARS="$INSTALL_DIR/app/*"
    fi

    echo "[INFO] Using the client-installed PostgreSQL service."

    # Run the license recovery tool
    "$JAVA_EXEC" -cp "$APP_JARS" com.saitech.pos.util.tools.LicenseRecoveryTool
    TOOL_EXIT=$?

    exit $TOOL_EXIT
fi

echo ""
read -p "Press enter to exit..."
