#!/bin/bash
# ArogyaPOS Single-Click Medicine Database Sync
# This script downloads the latest medicine master data from the central repository.

# CONFIGURATION - CHANGE THIS TO YOUR LIVE SERVER URL
SERVER_URL="https://raw.githubusercontent.com/saikatmac/ArogyaPOS-Master/main/latest_medicines.csv"
UPDATE_DIR="updates"
UPDATE_FILE="$UPDATE_DIR/medicines_update.csv"

echo "-----------------------------------------------"
echo " ArogyaPOS Medicine Database Sync System"
echo "-----------------------------------------------"

# Ensure update directory exists
mkdir -p "$UPDATE_DIR"

# Check internet connection
echo "Checking internet connection..."
ping -c 1 google.com > /dev/null 2>&1
if [ $? -ne 0 ]; then
    echo "[ERROR] No internet connection detected. Please connect to the internet and try again."
    read -n 1 -s -r -p "Press any key to exit..."
    exit 1
fi

echo "Connection established. Fetching latest database..."

# Download the file
# We use -L to follow redirects and -o to specify output
curl -L "$SERVER_URL" -o "$UPDATE_FILE"

if [ $? -eq 0 ]; then
    echo "[SUCCESS] Update file downloaded successfully to $UPDATE_FILE"
    echo "The updates will be applied automatically the next time you start ArogyaPOS."
else
    echo "[ERROR] Failed to download the update. Please check the SERVER_URL or your network."
fi

echo "-----------------------------------------------"
read -n 1 -s -r -p "Press any key to exit..."
