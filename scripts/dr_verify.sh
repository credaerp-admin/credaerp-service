#!/usr/bin/env bash
# ==============================================================================
# CredaERP - Disaster Recovery (DR) Backup Verification Tool
# ==============================================================================
# Purpose: Standalone validation of pg_dump backups (SHA-256 + pg_restore --list)
# Usage: ./dr_verify.sh /path/to/backup.backup
# ==============================================================================

set -eo pipefail

BACKUP_FILE="${1:-}"

# Check for backup file argument
if [[ -z "${BACKUP_FILE}" ]]; then
    echo "ERROR: Missing backup file argument."
    echo "Usage: $0 /path/to/backup_file.backup"
    exit 1
fi

# Check if file exists
if [[ ! -f "${BACKUP_FILE}" ]]; then
    echo "ERROR: Backup file does not exist: ${BACKUP_FILE}"
    exit 1
fi

echo "======================================================================"
echo "          CredaERP DR Backup Verification Engine v1.0"
echo "======================================================================"
echo "Target File: $(basename "${BACKUP_FILE}")"
echo "File Path:   ${BACKUP_FILE}"
echo "File Size:   $(du -h "${BACKUP_FILE}" | cut -f1)"
echo "----------------------------------------------------------------------"

# 1. Checksum Verification
echo -n "[1/2] Computing SHA-256 checksum... "
if command -v sha256sum &> /dev/null; then
    SHA256_HASH=$(sha256sum "${BACKUP_FILE}" | awk '{print $1}')
elif command -v shasum &> /dev/null; then
    SHA256_HASH=$(shasum -a 256 "${BACKUP_FILE}" | awk '{print $1}')
elif command -v md5 &> /dev/null; then # macOS fallback
    SHA256_HASH=$(shasum -a 256 "${BACKUP_FILE}" | awk '{print $1}')
else
    echo "FAILED"
    echo "WARNING: Could not find sha256sum or shasum in PATH. Skipping checksum computation."
    SHA256_HASH="UNKNOWN"
fi

if [[ "${SHA256_HASH}" != "UNKNOWN" ]]; then
    echo "PASSED"
    echo "      Computed Hash: ${SHA256_HASH}"
    echo "      (Compare this with the 'file_checksum' column in backup_history)"
fi

# 2. pg_restore Structure Probe
echo -n "[2/2] Probing pg_restore structural integrity... "

# Resolve pg_restore binary
PG_RESTORE_BIN="pg_restore"
if ! command -v pg_restore &> /dev/null; then
    # Look for PostgreSQL common directories on macOS / Linux
    COMMON_PATHS=(
        "/Library/PostgreSQL/17/bin/pg_restore"
        "/Library/PostgreSQL/16/bin/pg_restore"
        "/Library/PostgreSQL/15/bin/pg_restore"
        "/usr/local/opt/postgresql/bin/pg_restore"
        "/usr/local/bin/pg_restore"
        "/usr/bin/pg_restore"
    )
    for path in "${COMMON_PATHS[@]}"; do
        if [[ -x "${path}" ]]; then
            PG_RESTORE_BIN="${path}"
            break
        fi
    done
fi

if ! command -v "${PG_RESTORE_BIN}" &> /dev/null && [[ ! -x "${PG_RESTORE_BIN}" ]]; then
    echo "SKIPPED"
    echo "WARNING: 'pg_restore' command not found or not executable. Cannot check archive structure."
    echo "Install PostgreSQL client tools to perform structural verification."
    exit 0
fi

# Attempt to list contents
if OBJECT_LIST=$("${PG_RESTORE_BIN}" --list "${BACKUP_FILE}" 2>/dev/null); then
    # Exclude comments (starting with ;)
    OBJECT_COUNT=$(echo "${OBJECT_LIST}" | grep -v '^;' | wc -l | tr -d ' ')
    echo "PASSED"
    echo "      Format: PostgreSQL Custom Archive"
    echo "      Total DB Objects Detected: ${OBJECT_COUNT}"
    
    # Check for empty backups
    if [[ "${OBJECT_COUNT}" -eq 0 ]]; then
        echo "CRITICAL: Backup archive is structurally valid but contains 0 database objects!"
        exit 2
    fi
else
    echo "FAILED"
    echo "CRITICAL: pg_restore was unable to read the archive. The backup file is corrupted!"
    echo "Error Details:"
    "${PG_RESTORE_BIN}" --list "${BACKUP_FILE}" 2>&1 | head -n 5 || true
    exit 3
fi

echo "----------------------------------------------------------------------"
echo "VERIFICATION SUMMARY: SUCCESS"
echo "The backup file is structurally intact and readable."
echo "======================================================================"
