#!/bin/bash
set -euo pipefail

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

resolve_app_jar() {
    local candidates=(
        "$BUNDLE_DIR/ArogyaPOS.jar"
        "$BUNDLE_DIR/target/pos-1.0-SNAPSHOT.jar"
        "$SCRIPT_DIR/ArogyaPOS.jar"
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

APP_JAR_SRC="$(resolve_app_jar || true)"
if [[ -z "${APP_JAR_SRC:-}" ]]; then
    echo "[ERROR] ArogyaPOS.jar was not found."
    echo "Place the built application JAR in the same folder as this installer or build the release bundle first."
    exit 1
fi

echo "==================================================="
echo "         AROGYAPOS CLIENT INSTALLER (MAC)"
echo "==================================================="
echo "Source bundle : $BUNDLE_DIR"
echo "Install path  : $INSTALL_DIR"
echo

mkdir -p "$INSTALL_DIR" "$INSTALL_DIR/docs" "$DESKTOP_DIR"

install -m 0644 "$APP_JAR_SRC" "$INSTALL_DIR/ArogyaPOS.jar"
install -m 0755 "$BUNDLE_DIR/start.sh" "$INSTALL_DIR/start.sh"
install -m 0644 "$BUNDLE_DIR/start.bat" "$INSTALL_DIR/start.bat"
install -m 0755 "$DEPLOY_DIR/update_arogya.sh" "$INSTALL_DIR/update_arogya.sh"
install -m 0644 "$DEPLOY_DIR/update_arogya.bat" "$INSTALL_DIR/update_arogya.bat"
if [[ -f "$DEPLOY_DIR/config.template.properties" && ! -f "$INSTALL_DIR/config.properties" ]]; then
    install -m 0644 "$DEPLOY_DIR/config.template.properties" "$INSTALL_DIR/config.properties"
fi

if [[ -d "$DOC_SOURCE_DIR" ]]; then
    install -m 0644 "$DOC_SOURCE_DIR/PHARMACY_CLIENT_USER_GUIDE.md" "$INSTALL_DIR/docs/PHARMACY_CLIENT_USER_GUIDE.md"
    if [[ -f "$DOC_SOURCE_DIR/DEPLOYMENT_ENGINEER_GUIDE.md" ]]; then
        install -m 0644 "$DOC_SOURCE_DIR/DEPLOYMENT_ENGINEER_GUIDE.md" "$INSTALL_DIR/docs/DEPLOYMENT_ENGINEER_GUIDE.md"
    fi
    if [[ -f "$DOC_SOURCE_DIR/AROGYA_POS_PITCH_DECK.md" ]]; then
        install -m 0644 "$DOC_SOURCE_DIR/AROGYA_POS_PITCH_DECK.md" "$INSTALL_DIR/docs/AROGYA_POS_PITCH_DECK.md"
    fi
fi
if [[ -f "$DOC_SOURCE_DIR/CLIENT_TROUBLESHOOTING_AND_RESOLUTION_GUIDE.md" ]]; then
    install -m 0644 "$DOC_SOURCE_DIR/CLIENT_TROUBLESHOOTING_AND_RESOLUTION_GUIDE.md" "$INSTALL_DIR/docs/CLIENT_TROUBLESHOOTING_AND_RESOLUTION_GUIDE.md"
fi
if [[ -f "$DOC_SOURCE_DIR/README.md" ]]; then
    install -m 0644 "$DOC_SOURCE_DIR/README.md" "$INSTALL_DIR/docs/README.md"
fi
if [[ -f "$DOC_SOURCE_DIR/README_UPDATER.md" ]]; then
    install -m 0644 "$DOC_SOURCE_DIR/README_UPDATER.md" "$INSTALL_DIR/docs/README_UPDATER.md"
elif [[ -f "$DEPLOY_DIR/README_UPDATER.md" ]]; then
    install -m 0644 "$DEPLOY_DIR/README_UPDATER.md" "$INSTALL_DIR/docs/README_UPDATER.md"
fi
if [[ -f "$DOC_SOURCE_DIR/README_BACKUP_GUIDE.md" ]]; then
    install -m 0644 "$DOC_SOURCE_DIR/README_BACKUP_GUIDE.md" "$INSTALL_DIR/docs/README_BACKUP_GUIDE.md"
elif [[ -f "$DEPLOY_DIR/README_BACKUP_GUIDE.md" ]]; then
    install -m 0644 "$DEPLOY_DIR/README_BACKUP_GUIDE.md" "$INSTALL_DIR/docs/README_BACKUP_GUIDE.md"
fi
if [[ -f "$ASSET_SOURCE_DIR/arogyapos_icon.png" ]]; then
    mkdir -p "$INSTALL_DIR/assets"
    install -m 0644 "$ASSET_SOURCE_DIR/arogyapos_icon.png" "$INSTALL_DIR/assets/arogyapos_icon.png"
fi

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

echo "Installation complete."
echo
echo "Desktop launchers created:"
echo "  $DESKTOP_DIR/ArogyaPOS.command"
echo "  $DESKTOP_DIR/Update ArogyaPOS.command"
echo
echo "Important:"
echo "- Existing config.properties was preserved if already present."
echo "- Existing database is not touched by this installer."
echo "- On the first launch for a new site, ArogyaPOS will import the bundled medicine master and HSN master into the local database."
echo "- That first launch can take longer than normal. Do not force-close the app during the initial preload."
echo "- For updates, copy ArogyaPOS_update.jar into $INSTALL_DIR and run 'Update ArogyaPOS.command'."
