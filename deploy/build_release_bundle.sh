#!/bin/bash
set -euo pipefail

# ============================================================
#     AROGYAPOS RELEASE BUNDLE BUILDER
#
#  Options:
#    --with-runtime    Bundle Java JRE + PostgreSQL for offline install
#    (default)         Lean bundle - installer downloads if needed
# ============================================================

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
TIMESTAMP="$(date +%Y%m%d-%H%M%S)"
SEED_RESOURCE_ROOT="$ROOT_DIR/src/main/resources"
SEED_RESOURCES=(
    "data/hsn.json"
    "data/medicines.csv"
)
SANITIZE_ENTRIES=(
    "com/saitech/pos/util/LicenseGeneratorUtil.class"
    "com/saitech/pos/util/AdminRecoveryUtil.class"
    "com/saitech/pos/util/LicenseRecoveryUtil.class"
    "com/saitech/pos/util/SupportTenantResolver.class"
    "com/saitech/pos/util/SupportTenantResolver\$TenantOption.class"
    "com/saitech/pos/util/tools/AdminResetTool.class"
    "com/saitech/pos/util/tools/LicenseRecoveryTool.class"
)

BUNDLE_RUNTIME=false
if [[ "${1:-}" == "--with-runtime" ]]; then
    BUNDLE_RUNTIME=true
fi

if [[ "$BUNDLE_RUNTIME" == "true" ]]; then
    DIST_DIR="$ROOT_DIR/dist/ArogyaPOS-FullBundle-$TIMESTAMP"
    ZIP_PATH="$ROOT_DIR/dist/ArogyaPOS-FullBundle-$TIMESTAMP.zip"
else
    DIST_DIR="$ROOT_DIR/dist/ArogyaPOS-Release-$TIMESTAMP"
    ZIP_PATH="$ROOT_DIR/dist/ArogyaPOS-Release-$TIMESTAMP.zip"
fi

resolve_app_jar() {
    local candidates=(
        "$ROOT_DIR/ArogyaPOS.jar"
        "$ROOT_DIR/target/pos-1.0-SNAPSHOT.jar"
    )
    for candidate in "${candidates[@]}"; do
        if [[ -f "$candidate" ]]; then
            printf '%s\n' "$candidate"
            return 0
        fi
    done
    return 1
}

ensure_seed_resources() {
    local resource
    for resource in "${SEED_RESOURCES[@]}"; do
        if [[ ! -f "$SEED_RESOURCE_ROOT/$resource" ]]; then
            echo "[ERROR] Required offline seed resource missing: $SEED_RESOURCE_ROOT/$resource"
            exit 1
        fi
    done
    if ! command -v jar >/dev/null 2>&1; then
        echo "[ERROR] 'jar' command not found. Install a JDK before building the release bundle."
        exit 1
    fi
}

inject_seed_resources() {
    local target_jar="$1"
    jar uf "$target_jar" -C "$SEED_RESOURCE_ROOT" data
    for resource in "${SEED_RESOURCES[@]}"; do
        if ! jar tf "$target_jar" | grep -qx "$resource"; then
            echo "[ERROR] Failed to package offline seed resource into JAR: $resource"
            exit 1
        fi
    done
}

APP_JAR_SRC="$(resolve_app_jar || true)"
if [[ -z "${APP_JAR_SRC:-}" ]]; then
    echo "[ERROR] No built application JAR found."
    echo "Expected one of:"
    echo "  $ROOT_DIR/ArogyaPOS.jar"
    echo "  $ROOT_DIR/target/pos-1.0-SNAPSHOT.jar"
    echo ""
    echo "Run: mvn clean package -DskipTests"
    exit 1
fi

ensure_seed_resources

mkdir -p "$DIST_DIR/docs" "$DIST_DIR/assets" "$ROOT_DIR/dist"

# ---- Core app files ----
install -m 0644 "$APP_JAR_SRC" "$DIST_DIR/ArogyaPOS.jar"
inject_seed_resources "$DIST_DIR/ArogyaPOS.jar"
zip -qd "$DIST_DIR/ArogyaPOS.jar" "${SANITIZE_ENTRIES[@]}" >/dev/null 2>&1 || true

install -m 0755 "$ROOT_DIR/deploy/ArogyaPOS.command" "$DIST_DIR/ArogyaPOS.command"
install -m 0644 "$ROOT_DIR/deploy/ArogyaPOS.bat" "$DIST_DIR/ArogyaPOS.bat"
install -m 0644 "$ROOT_DIR/deploy/config.template.properties" "$DIST_DIR/config.template.properties"
install -m 0644 "$ROOT_DIR/README.md" "$DIST_DIR/README.md"
install -m 0644 "$ROOT_DIR/docs/PHARMACY_CLIENT_USER_GUIDE.md" "$DIST_DIR/docs/PHARMACY_CLIENT_USER_GUIDE.md"

if [[ -f "$ROOT_DIR/deploy/medicines_update.csv" ]]; then
    install -m 0644 "$ROOT_DIR/deploy/medicines_update.csv" "$DIST_DIR/medicines_update.csv"
fi

if [[ -f "$ROOT_DIR/assets/arogyapos_icon.png" ]]; then
    install -m 0644 "$ROOT_DIR/assets/arogyapos_icon.png" "$DIST_DIR/assets/arogyapos_icon.png"
fi

# ---- Bundle runtimes if requested ----
if [[ "$BUNDLE_RUNTIME" == "true" ]]; then
    RUNTIME_STAGING="$DIST_DIR/runtime"
    mkdir -p "$RUNTIME_STAGING"

    echo ""
    echo "Bundling runtimes for offline installation..."

    # Check for pre-downloaded runtimes in deploy/runtime/
    RUNTIME_SRC="$ROOT_DIR/deploy/runtime"

    # --- Java JRE ---
    if [[ -d "$RUNTIME_SRC/java" ]]; then
        echo "  Copying bundled Java from deploy/runtime/java/..."
        cp -R "$RUNTIME_SRC/java" "$RUNTIME_STAGING/java"
    elif [[ -f "$RUNTIME_SRC/jre.tar.gz" ]]; then
        echo "  Copying bundled Java archive..."
        cp "$RUNTIME_SRC/jre.tar.gz" "$RUNTIME_STAGING/jre.tar.gz"
    else
        echo "  Downloading Java 25 JRE (Adoptium Temurin)..."
        ARCH="$(uname -m)"
        if [[ "$ARCH" == "arm64" || "$ARCH" == "aarch64" ]]; then
            JRE_URL="https://api.adoptium.net/v3/binary/latest/25/ga/mac/aarch64/jre/hotspot/normal/eclipse"
        else
            JRE_URL="https://api.adoptium.net/v3/binary/latest/25/ga/mac/x64/jre/hotspot/normal/eclipse"
        fi
        curl -fsSL "$JRE_URL" -o "$RUNTIME_STAGING/jre.tar.gz"
        echo "  Java JRE downloaded."

        # Also download Windows JRE for cross-platform bundle
        echo "  Downloading Windows Java 25 JRE..."
        WIN_JRE_URL="https://api.adoptium.net/v3/binary/latest/25/ga/windows/x64/jre/hotspot/normal/eclipse"
        curl -fsSL "$WIN_JRE_URL" -o "$RUNTIME_STAGING/jre.zip"
        echo "  Windows Java JRE downloaded."
    fi

    # --- PostgreSQL ---
    if [[ -d "$RUNTIME_SRC/pgsql" ]]; then
        echo "  Copying bundled PostgreSQL from deploy/runtime/pgsql/..."
        cp -R "$RUNTIME_SRC/pgsql" "$RUNTIME_STAGING/pgsql"
    elif [[ -f "$RUNTIME_SRC/pgsql.tar.gz" ]]; then
        echo "  Copying bundled PostgreSQL archive..."
        cp "$RUNTIME_SRC/pgsql.tar.gz" "$RUNTIME_STAGING/pgsql.tar.gz"
    else
        echo "  NOTE: PostgreSQL binaries must be placed manually."
        echo "  For macOS: download from https://www.enterprisedb.com/download-postgresql-binaries"
        echo "             Extract and place in deploy/runtime/pgsql/"
        echo "  For Windows: download the zip archive from https://www.enterprisedb.com/download-postgresql-binaries"
        echo "             Place as deploy/runtime/pgsql.zip"
        echo "  Then re-run this script with --with-runtime"
    fi

    echo "  Runtime bundling complete."
fi

# ---- Create zip ----
(
    cd "$ROOT_DIR/dist"
    zip -qry "$ZIP_PATH" "$(basename "$DIST_DIR")"
)

echo ""
echo "============================================"
echo "Release bundle created:"
echo "  Folder: $DIST_DIR"
echo "  Zip   : $ZIP_PATH"
if [[ "$BUNDLE_RUNTIME" == "true" ]]; then
    echo "  Type  : FULL BUNDLE (includes runtimes)"
else
    echo "  Type  : LEAN (client machine must already provide Java 25 and PostgreSQL)"
fi
echo ""
echo "Next steps:"
echo "  1. Send the zip to the client or deployment engineer"
echo "  2. Client extracts the zip"
echo "  3. Client runs ArogyaPOS.bat (Windows) or ArogyaPOS.command (macOS)"
echo "  4. Everything else is automatic"
echo "============================================"
