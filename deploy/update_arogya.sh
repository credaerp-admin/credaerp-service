#!/bin/bash
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$APP_DIR"

echo "======================================================="
echo "           ArogyaPOS Zero-Loss Update Utility"
echo "======================================================="
echo

if [[ ! -f "ArogyaPOS_update.jar" ]]; then
    echo "[ERROR] ArogyaPOS_update.jar was not found in:"
    echo "        $APP_DIR"
    echo
    echo "Copy the new update JAR into this folder first."
    exit 1
fi

echo "[WARNING] This will close ArogyaPOS to apply the update."
echo "Please ensure no active bills are left unsaved."
echo
read -r -p "Press Enter to continue..."

echo
echo "[1/4] Closing ArogyaPOS if it is running..."
pkill -f "ArogyaPOS.jar" >/dev/null 2>&1 || true
sleep 2

echo "[2/4] Creating backup of current version..."
if [[ -f "ArogyaPOS.jar" ]]; then
    cp -f "ArogyaPOS.jar" "ArogyaPOS_backup.jar"
    echo "      Backup created as ArogyaPOS_backup.jar"
else
    echo "      Existing application JAR not found. Proceeding as fresh install."
fi

echo "[3/4] Applying new ArogyaPOS patch..."
mv -f "ArogyaPOS_update.jar" "ArogyaPOS.jar"

echo "[4/4] Restarting ArogyaPOS..."
nohup ./start.sh >/tmp/arogyapos-update.log 2>&1 &

echo
echo "======================================================="
echo " Update complete. ArogyaPOS is restarting."
echo "======================================================="
echo "If the app does not reopen automatically, double-click the ArogyaPOS launcher."
