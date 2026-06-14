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
        PGSQL_DIR="$INSTALL_DIR/pgsql"
    elif [ -f "$INSTALL_DIR/Contents/runtime/Contents/Home/bin/java" ]; then
        JAVA_EXEC="$INSTALL_DIR/Contents/runtime/Contents/Home/bin/java"
        APP_JARS="$INSTALL_DIR/Contents/Java/*"
        PGSQL_DIR="$INSTALL_DIR/Contents/pgsql"
    elif [ -f "$INSTALL_DIR/runtime/bin/java" ]; then
        JAVA_EXEC="$INSTALL_DIR/runtime/bin/java"
        APP_JARS="$INSTALL_DIR/app/*"
        PGSQL_DIR="$INSTALL_DIR/pgsql"
    else
        echo "[WARN] Bundled Java not found — falling back to system Java."
        JAVA_EXEC="java"
        APP_JARS="$INSTALL_DIR/app/*"
        PGSQL_DIR="$INSTALL_DIR/pgsql"
    fi

    PGDATA="$HOME/CredaERP/data/pgdata"
    PGLOG="$HOME/CredaERP/logs/pgsql.log"
    PG_CTL="$PGSQL_DIR/bin/pg_ctl"

    # Start bundled PostgreSQL (same way the app does on first run)
    PG_STARTED=false
    if [ -f "$PG_CTL" ]; then
        echo "[INFO] Starting bundled PostgreSQL database..."
        mkdir -p "$HOME/CredaERP/logs"
        "$PG_CTL" -D "$PGDATA" -l "$PGLOG" start
        sleep 3
        PG_STARTED=true
    else
        echo "[INFO] Bundled pg_ctl not found — assuming PostgreSQL is already running."
    fi

    # Run the license recovery tool
    "$JAVA_EXEC" -cp "$APP_JARS" com.saitech.pos.util.tools.LicenseRecoveryTool
    TOOL_EXIT=$?

    # Stop PostgreSQL if we started it
    if [ "$PG_STARTED" = true ]; then
        echo "[INFO] Stopping bundled PostgreSQL database..."
        "$PG_CTL" -D "$PGDATA" stop -m fast >/dev/null 2>&1
    fi

    exit $TOOL_EXIT
fi

echo ""
read -p "Press enter to exit..."
