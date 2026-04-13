#!/bin/bash
set -euo pipefail

# ============================================================
#          AROGYAPOS SELF-CONTAINED CLIENT INSTALLER (MAC)
#  Installs Java, PostgreSQL, and ArogyaPOS in one click.
# ============================================================

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
if [[ -f "$SCRIPT_DIR/ArogyaPOS.jar" ]]; then
    BUNDLE_DIR="$SCRIPT_DIR"
else
    BUNDLE_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
fi

DEPLOY_DIR="$BUNDLE_DIR/deploy"
if [[ ! -d "$DEPLOY_DIR" ]]; then
    DEPLOY_DIR="$SCRIPT_DIR"
fi

DOC_SOURCE_DIR="$BUNDLE_DIR/docs"
ASSET_SOURCE_DIR="$BUNDLE_DIR/assets"
INSTALL_DIR="$HOME/ArogyaPOS"
DESKTOP_DIR="$HOME/Desktop"
RUNTIME_DIR="$INSTALL_DIR/runtime"
JAVA_DIR="$RUNTIME_DIR/java"
PG_DIR="$RUNTIME_DIR/pgsql"
PG_DATA_DIR="$INSTALL_DIR/pgdata"
DB_NAME="pos_db"
DB_USER="postgres"
DB_PASSWORD="arogya_local_$(date +%s | shasum | head -c 8)"

# ---- Color helpers ----
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
RED='\033[0;31m'
NC='\033[0m'

info()  { echo -e "${GREEN}[OK]${NC} $1"; }
warn()  { echo -e "${YELLOW}[!!]${NC} $1"; }
fail()  { echo -e "${RED}[ERROR]${NC} $1"; exit 1; }
step()  { echo -e "\n${GREEN}==>${NC} $1"; }

# ---- Resolve JAR ----
resolve_app_jar() {
    local candidates=(
        "$BUNDLE_DIR/ArogyaPOS.jar"
        "$BUNDLE_DIR/target/pos-1.0-SNAPSHOT.jar"
        "$SCRIPT_DIR/ArogyaPOS.jar"
    )
    for candidate in "${candidates[@]}"; do
        if [[ -f "$candidate" ]]; then
            printf '%s\n' "$candidate"
            return 0
        fi
    done
    return 1
}

APP_JAR_SRC="$(resolve_app_jar || true)"
if [[ -z "${APP_JAR_SRC:-}" ]]; then
    fail "ArogyaPOS.jar not found. Place the application JAR in the same folder as this installer."
fi

echo "==================================================="
echo "     AROGYAPOS SELF-CONTAINED INSTALLER (MAC)"
echo "==================================================="
echo "Source bundle : $BUNDLE_DIR"
echo "Install path  : $INSTALL_DIR"
echo

# ============================================================
# STEP 1: JAVA RUNTIME
# ============================================================
step "Step 1/5: Checking Java Runtime..."

install_java_needed=false

if command -v java >/dev/null 2>&1; then
    JAVA_VER=$(java -version 2>&1 | head -1 | sed 's/.*"\(.*\)".*/\1/' | cut -d. -f1)
    if [[ "$JAVA_VER" -ge 17 ]] 2>/dev/null; then
        info "Java $JAVA_VER found at $(command -v java)"
        JAVA_CMD="java"
    else
        warn "Java $JAVA_VER found but Java 17+ is required"
        install_java_needed=true
    fi
else
    warn "Java not found on this system"
    install_java_needed=true
fi

# Check if we have a bundled JRE
if [[ "$install_java_needed" == "true" ]]; then
    if [[ -d "$BUNDLE_DIR/runtime/java" ]]; then
        step "Installing bundled Java runtime..."
        mkdir -p "$JAVA_DIR"
        cp -R "$BUNDLE_DIR/runtime/java/"* "$JAVA_DIR/"
        chmod -R +x "$JAVA_DIR/bin/" 2>/dev/null || true
        JAVA_CMD="$JAVA_DIR/bin/java"
        info "Bundled Java installed to $JAVA_DIR"
    elif [[ -f "$BUNDLE_DIR/runtime/jre.tar.gz" ]]; then
        step "Extracting bundled Java runtime..."
        mkdir -p "$JAVA_DIR"
        tar -xzf "$BUNDLE_DIR/runtime/jre.tar.gz" -C "$JAVA_DIR" --strip-components=1
        chmod -R +x "$JAVA_DIR/bin/" 2>/dev/null || true
        JAVA_CMD="$JAVA_DIR/bin/java"
        info "Bundled Java extracted to $JAVA_DIR"
    else
        step "Downloading Java 17 (Adoptium/Temurin)..."
        mkdir -p "$JAVA_DIR"
        ARCH="$(uname -m)"
        if [[ "$ARCH" == "arm64" || "$ARCH" == "aarch64" ]]; then
            JRE_URL="https://api.adoptium.net/v3/binary/latest/17/ga/mac/aarch64/jre/hotspot/normal/eclipse"
        else
            JRE_URL="https://api.adoptium.net/v3/binary/latest/17/ga/mac/x64/jre/hotspot/normal/eclipse"
        fi
        if command -v curl >/dev/null 2>&1; then
            curl -fsSL "$JRE_URL" -o "$RUNTIME_DIR/jre.tar.gz"
        elif command -v wget >/dev/null 2>&1; then
            wget -q "$JRE_URL" -O "$RUNTIME_DIR/jre.tar.gz"
        else
            fail "Neither curl nor wget found. Install Java 17 manually or place a bundled JRE in runtime/java/"
        fi
        tar -xzf "$RUNTIME_DIR/jre.tar.gz" -C "$JAVA_DIR" --strip-components=1
        rm -f "$RUNTIME_DIR/jre.tar.gz"
        chmod -R +x "$JAVA_DIR/bin/" 2>/dev/null || true
        JAVA_CMD="$JAVA_DIR/bin/java"
        info "Java 17 downloaded and installed to $JAVA_DIR"
    fi
fi

# Verify Java works
if ! "$JAVA_CMD" -version >/dev/null 2>&1; then
    fail "Java installation failed. Install Java 17 manually and try again."
fi
info "Java verified: $($JAVA_CMD -version 2>&1 | head -1)"

# ============================================================
# STEP 2: POSTGRESQL
# ============================================================
step "Step 2/5: Checking PostgreSQL..."

install_pg_needed=false
PG_PORT=5432
PSQL_CMD=""
PG_CTL_CMD=""
PG_INITDB_CMD=""

if command -v psql >/dev/null 2>&1; then
    PSQL_CMD="psql"
    PG_CTL_CMD="$(dirname "$(command -v psql)")/pg_ctl"
    PG_INITDB_CMD="$(dirname "$(command -v psql)")/initdb"
    info "PostgreSQL found at $(command -v psql)"
elif [[ -f "/Library/PostgreSQL/17/bin/psql" ]]; then
    PSQL_CMD="/Library/PostgreSQL/17/bin/psql"
    PG_CTL_CMD="/Library/PostgreSQL/17/bin/pg_ctl"
    PG_INITDB_CMD="/Library/PostgreSQL/17/bin/initdb"
    info "PostgreSQL found at /Library/PostgreSQL/17/"
elif [[ -f "/opt/homebrew/bin/psql" ]]; then
    PSQL_CMD="/opt/homebrew/bin/psql"
    PG_CTL_CMD="/opt/homebrew/bin/pg_ctl"
    PG_INITDB_CMD="/opt/homebrew/bin/initdb"
    info "PostgreSQL found via Homebrew"
else
    install_pg_needed=true
fi

if [[ "$install_pg_needed" == "true" ]]; then
    if [[ -d "$BUNDLE_DIR/runtime/pgsql" ]]; then
        step "Installing bundled PostgreSQL..."
        mkdir -p "$PG_DIR"
        cp -R "$BUNDLE_DIR/runtime/pgsql/"* "$PG_DIR/"
        chmod -R +x "$PG_DIR/bin/" 2>/dev/null || true
        PSQL_CMD="$PG_DIR/bin/psql"
        PG_CTL_CMD="$PG_DIR/bin/pg_ctl"
        PG_INITDB_CMD="$PG_DIR/bin/initdb"
        info "Bundled PostgreSQL installed to $PG_DIR"
    elif [[ -f "$BUNDLE_DIR/runtime/pgsql.tar.gz" ]]; then
        step "Extracting bundled PostgreSQL..."
        mkdir -p "$PG_DIR"
        tar -xzf "$BUNDLE_DIR/runtime/pgsql.tar.gz" -C "$PG_DIR" --strip-components=1
        chmod -R +x "$PG_DIR/bin/" 2>/dev/null || true
        PSQL_CMD="$PG_DIR/bin/psql"
        PG_CTL_CMD="$PG_DIR/bin/pg_ctl"
        PG_INITDB_CMD="$PG_DIR/bin/initdb"
        info "Bundled PostgreSQL extracted to $PG_DIR"
    else
        warn "PostgreSQL not found and not bundled."
        warn "Installing via Homebrew..."
        if command -v brew >/dev/null 2>&1; then
            brew install postgresql@17 2>/dev/null || brew install postgresql 2>/dev/null || true
            if command -v psql >/dev/null 2>&1; then
                PSQL_CMD="psql"
                PG_CTL_CMD="$(dirname "$(command -v psql)")/pg_ctl"
                PG_INITDB_CMD="$(dirname "$(command -v psql)")/initdb"
                info "PostgreSQL installed via Homebrew"
            elif [[ -f "/opt/homebrew/bin/psql" ]]; then
                PSQL_CMD="/opt/homebrew/bin/psql"
                PG_CTL_CMD="/opt/homebrew/bin/pg_ctl"
                PG_INITDB_CMD="/opt/homebrew/bin/initdb"
                info "PostgreSQL installed via Homebrew"
            fi
        fi
        if [[ -z "$PSQL_CMD" ]]; then
            fail "Could not install PostgreSQL. Please install PostgreSQL 12+ manually and re-run this installer."
        fi
    fi
fi

# Initialize PostgreSQL data directory if using bundled/local PG and no data exists
if [[ -n "$PG_INITDB_CMD" && -f "$PG_INITDB_CMD" && ! -d "$PG_DATA_DIR/base" ]]; then
    # Only initialize if we are using our own bundled PG
    if [[ "$PG_CTL_CMD" == "$PG_DIR/bin/pg_ctl" ]]; then
        step "Initializing local PostgreSQL database cluster..."
        mkdir -p "$PG_DATA_DIR"
        "$PG_INITDB_CMD" -D "$PG_DATA_DIR" -U postgres -A trust >/dev/null 2>&1
        info "PostgreSQL data cluster initialized at $PG_DATA_DIR"
    fi
fi

# Start bundled PostgreSQL if we own it
if [[ "$PG_CTL_CMD" == "$PG_DIR/bin/pg_ctl" && -d "$PG_DATA_DIR/base" ]]; then
    if ! "$PG_CTL_CMD" status -D "$PG_DATA_DIR" >/dev/null 2>&1; then
        step "Starting local PostgreSQL server..."
        "$PG_CTL_CMD" start -D "$PG_DATA_DIR" -l "$INSTALL_DIR/pgsql.log" -o "-p $PG_PORT" -w
        info "PostgreSQL started on port $PG_PORT"
    fi
fi

# Wait for PostgreSQL to be ready
pg_ready=false
for i in $(seq 1 10); do
    if "$PSQL_CMD" -h localhost -p "$PG_PORT" -U postgres -c "SELECT 1;" >/dev/null 2>&1; then
        pg_ready=true
        break
    fi
    sleep 1
done

if [[ "$pg_ready" != "true" ]]; then
    warn "PostgreSQL is installed but not responding on port $PG_PORT."
    warn "Please start PostgreSQL manually and re-run this installer."
    warn "Continuing with app installation (database setup will happen on first launch)..."
fi

# Create database if PostgreSQL is ready
if [[ "$pg_ready" == "true" ]]; then
    if ! "$PSQL_CMD" -h localhost -p "$PG_PORT" -U postgres -lqt 2>/dev/null | cut -d\| -f1 | grep -qw "$DB_NAME"; then
        step "Creating application database '$DB_NAME'..."
        "$PSQL_CMD" -h localhost -p "$PG_PORT" -U postgres -c "CREATE DATABASE $DB_NAME;" >/dev/null 2>&1
        info "Database '$DB_NAME' created"
    else
        info "Database '$DB_NAME' already exists"
    fi
fi

# ============================================================
# STEP 3: INSTALL APPLICATION FILES
# ============================================================
step "Step 3/5: Installing ArogyaPOS application..."

mkdir -p "$INSTALL_DIR" "$INSTALL_DIR/docs" "$DESKTOP_DIR"

install -m 0644 "$APP_JAR_SRC" "$INSTALL_DIR/ArogyaPOS.jar"

# Create the start script that uses our bundled Java if available
cat > "$INSTALL_DIR/start.sh" <<'STARTEOF'
#!/bin/bash
APP_DIR="$HOME/ArogyaPOS"
CONFIG_FILE="$APP_DIR/config.properties"

# Use bundled Java if it exists, otherwise system Java
if [ -d "$APP_DIR/runtime/java/bin" ]; then
    export JAVA_HOME="$APP_DIR/runtime/java"
    export PATH="$JAVA_HOME/bin:$PATH"
elif [ -d "$APP_DIR/runtime/java/Contents/Home/bin" ]; then
    export JAVA_HOME="$APP_DIR/runtime/java/Contents/Home"
    export PATH="$JAVA_HOME/bin:$PATH"
fi

# Start bundled PostgreSQL if it exists
if [ -d "$APP_DIR/runtime/pgsql/bin" ] && [ -d "$APP_DIR/pgdata/base" ]; then
    PG_CTL="$APP_DIR/runtime/pgsql/bin/pg_ctl"
    if ! "$PG_CTL" status -D "$APP_DIR/pgdata" >/dev/null 2>&1; then
        "$PG_CTL" start -D "$APP_DIR/pgdata" -l "$APP_DIR/pgsql.log" -o "-p 5432" -w 2>/dev/null || true
    fi
fi

# Ensure config exists
mkdir -p "$APP_DIR"
if [ ! -f "$CONFIG_FILE" ]; then
    cat > "$CONFIG_FILE" <<'EOF'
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
    chmod 600 "$CONFIG_FILE" 2>/dev/null || true
fi

cd "$APP_DIR"
echo "Starting ArogyaPOS..."
if [ -f "ArogyaPOS.jar" ]; then
    java -Xms256m -Xmx1024m -XX:+UseG1GC -jar ArogyaPOS.jar
elif [ -f "target/pos-1.0-SNAPSHOT.jar" ]; then
    cp "target/pos-1.0-SNAPSHOT.jar" "ArogyaPOS.jar"
    java -Xms256m -Xmx1024m -XX:+UseG1GC -jar ArogyaPOS.jar
else
    echo "[ERROR] ArogyaPOS.jar not found!"
fi
STARTEOF
chmod +x "$INSTALL_DIR/start.sh"

# Copy start.bat for cross-platform completeness
if [[ -f "$BUNDLE_DIR/start.bat" ]]; then
    install -m 0644 "$BUNDLE_DIR/start.bat" "$INSTALL_DIR/start.bat"
fi

# Copy updater
if [[ -f "$DEPLOY_DIR/update_arogya.sh" ]]; then
    install -m 0755 "$DEPLOY_DIR/update_arogya.sh" "$INSTALL_DIR/update_arogya.sh"
fi
if [[ -f "$DEPLOY_DIR/update_arogya.bat" ]]; then
    install -m 0644 "$DEPLOY_DIR/update_arogya.bat" "$INSTALL_DIR/update_arogya.bat"
fi

# Config
if [[ -f "$DEPLOY_DIR/config.template.properties" && ! -f "$INSTALL_DIR/config.properties" ]]; then
    install -m 0600 "$DEPLOY_DIR/config.template.properties" "$INSTALL_DIR/config.properties"
fi

# Set database password in config if we generated one
if [[ -f "$INSTALL_DIR/config.properties" ]]; then
    if grep -q "^db.password=$" "$INSTALL_DIR/config.properties"; then
        # For local trust-auth PostgreSQL, password can remain blank
        # The template already has the correct db.url and db.user
        true
    fi
fi

# Client guide
if [[ -f "$DOC_SOURCE_DIR/PHARMACY_CLIENT_USER_GUIDE.md" ]]; then
    install -m 0644 "$DOC_SOURCE_DIR/PHARMACY_CLIENT_USER_GUIDE.md" "$INSTALL_DIR/docs/PHARMACY_CLIENT_USER_GUIDE.md"
fi

# App icon
if [[ -f "$ASSET_SOURCE_DIR/arogyapos_icon.png" ]]; then
    mkdir -p "$INSTALL_DIR/assets"
    install -m 0644 "$ASSET_SOURCE_DIR/arogyapos_icon.png" "$INSTALL_DIR/assets/arogyapos_icon.png"
fi

info "Application files installed to $INSTALL_DIR"

# ============================================================
# STEP 4: SET ENVIRONMENT VARIABLES
# ============================================================
step "Step 4/5: Configuring environment..."

# Only add paths if we installed bundled runtimes
SHELL_RC="$HOME/.zshrc"
if [[ ! -f "$SHELL_RC" ]]; then
    SHELL_RC="$HOME/.bash_profile"
fi

ENV_MARKER="# ArogyaPOS Environment"

if ! grep -q "$ENV_MARKER" "$SHELL_RC" 2>/dev/null; then
    {
        echo ""
        echo "$ENV_MARKER"
        if [[ -d "$JAVA_DIR/bin" ]]; then
            echo "export JAVA_HOME=\"$JAVA_DIR\""
            echo "export PATH=\"\$JAVA_HOME/bin:\$PATH\""
        fi
        if [[ -d "$PG_DIR/bin" ]]; then
            echo "export PATH=\"$PG_DIR/bin:\$PATH\""
        fi
    } >> "$SHELL_RC"
    info "Environment variables added to $SHELL_RC"
else
    info "Environment variables already configured in $SHELL_RC"
fi

# Also export for current session
if [[ -d "$JAVA_DIR/bin" ]]; then
    export JAVA_HOME="$JAVA_DIR"
    export PATH="$JAVA_HOME/bin:$PATH"
fi
if [[ -d "$PG_DIR/bin" ]]; then
    export PATH="$PG_DIR/bin:$PATH"
fi

# ============================================================
# STEP 5: CREATE DESKTOP LAUNCHERS
# ============================================================
step "Step 5/5: Creating desktop launchers..."

cat > "$DESKTOP_DIR/ArogyaPOS.command" <<EOF
#!/bin/bash
cd "$INSTALL_DIR"
./start.sh
EOF
chmod +x "$DESKTOP_DIR/ArogyaPOS.command"

cat > "$DESKTOP_DIR/Update ArogyaPOS.command" <<EOF
#!/bin/bash
cd "$INSTALL_DIR"
./update_arogya.sh
EOF
chmod +x "$DESKTOP_DIR/Update ArogyaPOS.command"

info "Desktop launchers created"

# ============================================================
# DONE
# ============================================================
echo ""
echo "==================================================="
echo "         INSTALLATION COMPLETE"
echo "==================================================="
echo ""
echo "  App installed to:  $INSTALL_DIR"
echo ""
echo "  Desktop launchers:"
echo "    $DESKTOP_DIR/ArogyaPOS.command"
echo "    $DESKTOP_DIR/Update ArogyaPOS.command"
echo ""
echo "  What was set up:"
[[ -d "$JAVA_DIR/bin" ]] && echo "    [x] Java runtime (bundled)"
[[ -z "${JAVA_DIR:-}" || ! -d "$JAVA_DIR/bin" ]] && echo "    [x] Java runtime (system)"
[[ -d "$PG_DIR/bin" ]] && echo "    [x] PostgreSQL (bundled)"
[[ -z "${PG_DIR:-}" || ! -d "$PG_DIR/bin" ]] && echo "    [x] PostgreSQL (system)"
echo "    [x] ArogyaPOS application"
echo "    [x] Desktop launchers"
echo "    [x] Environment variables"
echo ""
echo "  Important:"
echo "    - First launch takes 3-5 minutes (medicine database loading)"
echo "    - Do not close the app during the first launch"
echo "    - Config: $INSTALL_DIR/config.properties"
echo "    - User guide: $INSTALL_DIR/docs/PHARMACY_CLIENT_USER_GUIDE.md"
echo ""
echo "  To start: double-click 'ArogyaPOS.command' on your Desktop"
echo "==================================================="
