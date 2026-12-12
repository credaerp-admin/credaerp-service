#!/usr/bin/env bash
set -euo pipefail

# Create a custom-format PostgreSQL backup and restore it into an isolated
# temporary database. This never overwrites the source database.
# Configure PGHOST/PGPORT/PGUSER/PGPASSWORD/PGDATABASE.

PG_BIN="${PG_BIN:-}"
PGHOST="${PGHOST:-localhost}"
PGPORT="${PGPORT:-5432}"
PGDATABASE="${PGDATABASE:-pos_db}"
PGUSER="${PGUSER:-postgres}"
PGCONNECT_TIMEOUT="${PGCONNECT_TIMEOUT:-10}"
BACKUP_FILE="${BACKUP_FILE:-${TMPDIR:-/tmp}/credaerp-procurement-rehearsal-$(date -u +%Y%m%dT%H%M%SZ).dump}"
RESTORE_DATABASE="${RESTORE_DATABASE:-credaerp_restore_rehearsal_$$}"
TENANT_ID="${TENANT_ID:-1}"
RUN_RESTORED_PREFLIGHT="${RUN_RESTORED_PREFLIGHT:-1}"
export PGHOST PGPORT PGUSER PGCONNECT_TIMEOUT TENANT_ID

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

if [[ -n "$PG_BIN" ]]; then
    export PATH="$PG_BIN:$PATH"
fi

for tool in pg_dump pg_restore createdb dropdb psql; do
    if ! command -v "$tool" >/dev/null 2>&1; then
        echo "ERROR: $tool is required. Set PG_BIN to the PostgreSQL client bin directory." >&2
        exit 1
    fi
done

cleanup() {
    dropdb --if-exists --host="$PGHOST" --port="$PGPORT" --username="$PGUSER" "$RESTORE_DATABASE" >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo "Creating backup: $BACKUP_FILE"
pg_dump --format=custom --file="$BACKUP_FILE" \
    --host="$PGHOST" --port="$PGPORT" --username="$PGUSER" "$PGDATABASE"

if [[ ! -s "$BACKUP_FILE" ]]; then
    echo "ERROR: backup file is missing or empty: $BACKUP_FILE" >&2
    exit 1
fi

echo "Checking backup archive structure"
pg_restore --list "$BACKUP_FILE" >/dev/null

echo "Creating isolated restore database: $RESTORE_DATABASE"
createdb --host="$PGHOST" --port="$PGPORT" --username="$PGUSER" "$RESTORE_DATABASE"

echo "Restoring into isolated database"
pg_restore --exit-on-error --no-owner --no-privileges \
    --host="$PGHOST" --port="$PGPORT" --username="$PGUSER" \
    --dbname="$RESTORE_DATABASE" "$BACKUP_FILE"

echo "Checking restored procurement schema"
PGDATABASE="$RESTORE_DATABASE" psql -X -v ON_ERROR_STOP=1 -Atc "
SELECT CASE
  WHEN to_regclass('public.smart_procurement_draft') IS NOT NULL
   AND to_regclass('public.flyway_schema_history') IS NOT NULL
  THEN 'restored_schema=PASS'
  ELSE 'restored_schema=FAIL'
END;
SELECT CASE
  WHEN COALESCE((SELECT MAX(version::integer) FROM flyway_schema_history WHERE success AND version ~ '^[0-9]+$'), 0) >= 131
  THEN 'restored_flyway_v131=PASS'
  ELSE 'restored_flyway_v131=FAIL'
END;
"

if [[ "$RUN_RESTORED_PREFLIGHT" == "1" ]]; then
    echo "Running full procurement preflight against restored database"
    PGDATABASE="$RESTORE_DATABASE" \
    DATABASE_URL="" \
    RUN_BACKUP_RESTORE_REHEARSAL=0 \
    RUN_RESTORED_PREFLIGHT=0 \
    REQUIRE_RECENT_BACKUP=0 \
    "$ROOT_DIR/scripts/procurement_go_live_preflight.sh"
fi

echo "Backup/restore rehearsal passed: $BACKUP_FILE"
