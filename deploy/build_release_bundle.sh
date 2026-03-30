#!/bin/bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
TIMESTAMP="$(date +%Y%m%d-%H%M%S)"
DIST_DIR="$ROOT_DIR/dist/ArogyaPOS-Release-$TIMESTAMP"
ZIP_PATH="$ROOT_DIR/dist/ArogyaPOS-Release-$TIMESTAMP.zip"
SEED_RESOURCE_ROOT="$ROOT_DIR/src/main/resources"
SEED_RESOURCES=(
    "data/hsn.json"
    "data/medicine_master_seed.csv"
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

resolve_app_jar() {
    local candidates=(
        "$ROOT_DIR/ArogyaPOS.jar"
        "$ROOT_DIR/target/pos-1.0-SNAPSHOT.jar"
    )
    local candidate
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
    local resource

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
    exit 1
fi

ensure_seed_resources

mkdir -p "$DIST_DIR/docs" "$DIST_DIR/assets" "$ROOT_DIR/dist"

install -m 0644 "$APP_JAR_SRC" "$DIST_DIR/ArogyaPOS.jar"
inject_seed_resources "$DIST_DIR/ArogyaPOS.jar"
zip -qd "$DIST_DIR/ArogyaPOS.jar" "${SANITIZE_ENTRIES[@]}" >/dev/null 2>&1 || true
install -m 0755 "$ROOT_DIR/start.sh" "$DIST_DIR/start.sh"
install -m 0644 "$ROOT_DIR/start.bat" "$DIST_DIR/start.bat"
install -m 0755 "$ROOT_DIR/deploy/install_client.sh" "$DIST_DIR/install_client.sh"
install -m 0755 "$ROOT_DIR/deploy/install_client.command" "$DIST_DIR/install_client.command"
install -m 0644 "$ROOT_DIR/deploy/install_client.bat" "$DIST_DIR/install_client.bat"
install -m 0755 "$ROOT_DIR/deploy/update_arogya.sh" "$DIST_DIR/update_arogya.sh"
install -m 0755 "$ROOT_DIR/deploy/update_arogya.command" "$DIST_DIR/update_arogya.command"
install -m 0644 "$ROOT_DIR/deploy/update_arogya.bat" "$DIST_DIR/update_arogya.bat"
install -m 0644 "$ROOT_DIR/deploy/config.template.properties" "$DIST_DIR/config.template.properties"
install -m 0644 "$ROOT_DIR/README.md" "$DIST_DIR/README.md"
install -m 0644 "$ROOT_DIR/docs/README.md" "$DIST_DIR/docs/README.md"
install -m 0644 "$ROOT_DIR/docs/PHARMACY_CLIENT_USER_GUIDE.md" "$DIST_DIR/docs/PHARMACY_CLIENT_USER_GUIDE.md"
install -m 0644 "$ROOT_DIR/docs/AROGYA_POS_PITCH_DECK.md" "$DIST_DIR/docs/AROGYA_POS_PITCH_DECK.md"
install -m 0644 "$ROOT_DIR/docs/DEPLOYMENT_ENGINEER_GUIDE.md" "$DIST_DIR/docs/DEPLOYMENT_ENGINEER_GUIDE.md"
install -m 0644 "$ROOT_DIR/docs/CLIENT_TROUBLESHOOTING_AND_RESOLUTION_GUIDE.md" "$DIST_DIR/docs/CLIENT_TROUBLESHOOTING_AND_RESOLUTION_GUIDE.md"
install -m 0644 "$ROOT_DIR/deploy/README_UPDATER.md" "$DIST_DIR/docs/README_UPDATER.md"
install -m 0644 "$ROOT_DIR/deploy/README_BACKUP_GUIDE.md" "$DIST_DIR/docs/README_BACKUP_GUIDE.md"
install -m 0644 "$ROOT_DIR/assets/arogyapos_icon.png" "$DIST_DIR/assets/arogyapos_icon.png"

(
    cd "$ROOT_DIR/dist"
    zip -qry "$ZIP_PATH" "$(basename "$DIST_DIR")"
)

echo "Release bundle created:"
echo "  Folder: $DIST_DIR"
echo "  Zip   : $ZIP_PATH"
echo
echo "Next steps:"
echo "- Send the zip to the deployment engineer or client."
echo "- Client runs install_client.bat on Windows or install_client.command on macOS."
echo "- On first launch for a new site, ArogyaPOS will preload offline medicine and HSN masters into the local database."
