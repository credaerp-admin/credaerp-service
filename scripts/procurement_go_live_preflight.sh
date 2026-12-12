#!/usr/bin/env bash
set -euo pipefail

# Non-destructive release preflight for pharmacy, retail, and apparel procurement.
# Configure PGHOST/PGPORT/PGDATABASE/PGUSER/PGPASSWORD or DATABASE_URL.

export PGHOST="${PGHOST:-localhost}"
export PGPORT="${PGPORT:-5432}"
export PGDATABASE="${PGDATABASE:-pos_db}"
export PGUSER="${PGUSER:-postgres}"
DATABASE_URL="${DATABASE_URL:-}"
export PGCONNECT_TIMEOUT="${PGCONNECT_TIMEOUT:-10}"
export REQUIRED_FLYWAY_VERSION="${REQUIRED_FLYWAY_VERSION:-131}"
TENANT_ID="${TENANT_ID:-1}"

if [[ ! "$TENANT_ID" =~ ^[0-9]+$ ]] || (( TENANT_ID < 1 )); then
  echo "ERROR: TENANT_ID must be a positive integer." >&2
  exit 1
fi

if [[ "${REQUIRE_CREDAERP_PEPPER:-0}" == "1" ]]; then
  pepper_file="${CREDAERP_PEPPER_FILE:-${HOME}/CredaERP/keystore}"
  if [[ -z "${CREDAERP_PEPPER:-}" && ! -s "$pepper_file" ]]; then
    echo "ERROR: CREDAERP_PEPPER or a non-empty protected pepper file is required." >&2
    exit 1
  fi
  if [[ -z "${CREDAERP_PEPPER:-}" && -f "$pepper_file" ]]; then
    pepper_mode="$(stat -f '%Lp' "$pepper_file" 2>/dev/null || stat -c '%a' "$pepper_file" 2>/dev/null || true)"
    pepper_mode="${pepper_mode##*[^0-9]}"
    pepper_mode="${pepper_mode: -3}"
    if [[ ! "$pepper_mode" =~ ^[0-7]{3}$ ]] || (( 8#$pepper_mode & 8#077 )); then
      echo "ERROR: pepper file must be owner-only (mode 600 or stricter): $pepper_file" >&2
      exit 1
    fi
  fi
  echo "Application secret pepper configuration: PASS"
fi

if [[ "${REQUIRE_MONITORING_ACK:-0}" == "1" ]]; then
  if [[ "${GO_LIVE_MONITORING_ACK:-}" != "I_UNDERSTAND_MONITORING_IS_CONFIGURED" ]]; then
    echo "ERROR: release-owner monitoring acknowledgement is required." >&2
    exit 1
  fi
  echo "Monitoring acknowledgement: PASS"
fi

if [[ -n "${PG_BIN:-}" ]]; then
  export PATH="$PG_BIN:$PATH"
fi

if ! command -v psql >/dev/null 2>&1; then
  echo "ERROR: psql is required. Set PG_BIN to the PostgreSQL client bin directory." >&2
  exit 1
fi
PSQL=("$(command -v psql)" -X -v ON_ERROR_STOP=1 -AtF '|')
if [[ -n "$DATABASE_URL" ]]; then
  PSQL+=(--dbname="$DATABASE_URL")
fi
run_sql() { "${PSQL[@]}" -c "$1"; }

echo "Checking PostgreSQL connectivity..."
run_sql "SELECT current_database(), current_setting('server_version');"

if [[ "${REQUIRE_GEMINI_API_KEY:-0}" == "1" ]]; then
  echo "Checking tenant Gemini OCR configuration..."
  gemini_key_count="$(run_sql "SELECT count(*) FROM company_settings WHERE tenant_id = ${TENANT_ID} AND gemini_api_key IS NOT NULL AND btrim(gemini_api_key) <> '';" 2>/dev/null || true)"
  if [[ "$gemini_key_count" != "1" ]]; then
    echo "ERROR: tenant ${TENANT_ID} does not have exactly one configured Gemini API key." >&2
    exit 1
  fi
  echo "Tenant Gemini OCR configuration: PASS"
fi

if [[ "${REQUIRE_RECENT_BACKUP:-0}" == "1" ]]; then
  max_backup_age_hours="${MAX_BACKUP_AGE_HOURS:-24}"
  if [[ ! "$max_backup_age_hours" =~ ^[0-9]+$ ]] || (( max_backup_age_hours < 1 )); then
    echo "ERROR: MAX_BACKUP_AGE_HOURS must be a positive integer." >&2
    exit 1
  fi
  echo "Checking verified backup freshness (<= ${max_backup_age_hours} hours)..."
  recent_backup_count="$(run_sql "SELECT count(*) FROM backup_verification_log v JOIN backup_history h ON h.id = v.backup_history_id WHERE h.tenant_id = ${TENANT_ID} AND h.status = 'SUCCESS' AND v.tenant_id = ${TENANT_ID} AND v.result = 'PASSED' AND v.verified_at >= CURRENT_TIMESTAMP - INTERVAL '${max_backup_age_hours} hours';" 2>/dev/null || true)"
  if [[ ! "$recent_backup_count" =~ ^[0-9]+$ ]] || (( recent_backup_count < 1 )); then
    echo "ERROR: no verified successful backup for tenant ${TENANT_ID} is within ${max_backup_age_hours} hours." >&2
    exit 1
  fi
  echo "Verified backup freshness: PASS"
fi

echo "Checking migration version..."
version="$(run_sql "SELECT COALESCE(MAX(version::integer), 0) FROM flyway_schema_history WHERE success = true AND version ~ '^[0-9]+$';")"
if [[ ! "$version" =~ ^[0-9]+$ ]] || (( version < REQUIRED_FLYWAY_VERSION )); then
  echo "ERROR: expected Flyway version >= $REQUIRED_FLYWAY_VERSION, found '$version'" >&2
  exit 1
fi

echo "Checking durable procurement schema and guards..."
run_sql "DO \$\$
DECLARE missing integer;
BEGIN
  IF to_regclass('public.smart_procurement_draft') IS NULL THEN
    RAISE EXCEPTION 'smart_procurement_draft is missing';
  END IF;
  IF to_regclass('public.v_variant_stock_reconciliation') IS NULL THEN
    RAISE EXCEPTION 'v_variant_stock_reconciliation is missing';
  END IF;
  IF to_regclass('public.active_barcode_identity') IS NULL THEN
    RAISE EXCEPTION 'active_barcode_identity is missing';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_indexes WHERE schemaname = 'public' AND indexname = 'uq_purchase_invoice_tenant_vendor_invoice')
     OR NOT EXISTS (SELECT 1 FROM pg_indexes WHERE schemaname = 'public' AND indexname = 'uq_active_variant_tenant_barcode')
     OR NOT EXISTS (SELECT 1 FROM pg_indexes WHERE schemaname = 'public' AND indexname = 'uq_active_variant_tenant_sku') THEN
    RAISE EXCEPTION 'procurement identity unique index is missing';
  END IF;
  SELECT count(*) INTO missing FROM (VALUES
    ('source_storage_path'), ('source_document_hash'), ('request_key')
  ) AS required(column_name)
  WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.columns c
    WHERE c.table_schema = 'public' AND c.table_name = 'smart_procurement_draft'
      AND c.column_name = required.column_name
  );
  IF missing > 0 THEN RAISE EXCEPTION 'procurement evidence/idempotency columns are incomplete'; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_guard_procurement_identity_duplicates')
     OR NOT EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_guard_active_variant_identity_duplicates')
     OR NOT EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_guard_active_item_barcode_identity')
     OR NOT EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_guard_active_variant_cross_item_barcode') THEN
    RAISE EXCEPTION 'procurement identity guard trigger is missing';
  END IF;
END
\$\$;"

echo "Checking duplicate identity data..."
duplicate_invoice="$(run_sql "SELECT count(*) FROM (SELECT tenant_id, vendor_id, lower(btrim(vendor_invoice_no)) key FROM purchase_invoice WHERE vendor_invoice_no IS NOT NULL AND btrim(vendor_invoice_no) <> '' GROUP BY tenant_id, vendor_id, lower(btrim(vendor_invoice_no)) HAVING count(*) > 1) d;")"
duplicate_variant="$(run_sql "SELECT count(*) FROM (SELECT tenant_id, lower(btrim(barcode)) key FROM item_variant WHERE is_active AND barcode IS NOT NULL AND btrim(barcode) <> '' GROUP BY tenant_id, lower(btrim(barcode)) HAVING count(*) > 1) d;")"
duplicate_sku="$(run_sql "SELECT count(*) FROM (SELECT tenant_id, lower(btrim(sku)) key FROM item_variant WHERE is_active AND sku IS NOT NULL AND btrim(sku) <> '' GROUP BY tenant_id, lower(btrim(sku)) HAVING count(*) > 1) d;")"
duplicate_item_variant_barcode="$(run_sql "SELECT count(*) FROM (SELECT tenant_id, lower(btrim(barcode)) key FROM (SELECT tenant_id, barcode FROM item WHERE is_active AND barcode IS NOT NULL AND btrim(barcode) <> '' UNION ALL SELECT tenant_id, barcode FROM item_variant WHERE is_active AND barcode IS NOT NULL AND btrim(barcode) <> '') identities GROUP BY tenant_id, lower(btrim(barcode)) HAVING count(*) > 1) d;")"
registry_drift="$(run_sql "WITH expected AS (SELECT tenant_id, lower(btrim(barcode)) AS barcode_key, id AS item_id, NULL::bigint AS variant_id FROM item WHERE is_active AND barcode IS NOT NULL AND btrim(barcode) <> '' UNION ALL SELECT tenant_id, lower(btrim(barcode)), NULL::bigint, id FROM item_variant WHERE is_active AND barcode IS NOT NULL AND btrim(barcode) <> ''), actual AS (SELECT tenant_id, barcode_key, item_id, variant_id FROM active_barcode_identity), drift AS ((SELECT * FROM expected EXCEPT SELECT * FROM actual) UNION ALL (SELECT * FROM actual EXCEPT SELECT * FROM expected)) SELECT count(*) FROM drift;")"
printf 'duplicate vendor invoice keys: %s\n' "$duplicate_invoice"
printf 'duplicate active variant barcodes: %s\n' "$duplicate_variant"
printf 'duplicate active variant SKUs: %s\n' "$duplicate_sku"
printf 'duplicate active item/variant barcodes: %s\n' "$duplicate_item_variant_barcode"
printf 'active barcode registry drift rows: %s\n' "$registry_drift"
if (( duplicate_invoice > 0 || duplicate_variant > 0 || duplicate_sku > 0 || duplicate_item_variant_barcode > 0 || registry_drift > 0 )); then
  echo "ERROR: resolve duplicate identity data before go-live" >&2
  exit 1
fi

stock_mismatch="$(run_sql "SELECT count(*) FROM v_variant_stock_reconciliation WHERE unallocated_stock < 0;")"
printf 'variant stock reconciliation mismatches: %s\n' "$stock_mismatch"
if (( stock_mismatch > 0 )); then
  echo "ERROR: parent item stock is below active variant stock total" >&2
  exit 1
fi

evidence_dir="${PROCUREMENT_EVIDENCE_DIR:-${HOME}/CredaERP/procurement-evidence}"
if [[ ! -d "$evidence_dir" ]]; then
  echo "NOTE: evidence directory does not exist yet; it will be created on first mobile upload: $evidence_dir"
elif [[ ! -w "$evidence_dir" ]]; then
  echo "ERROR: evidence directory is not writable: $evidence_dir" >&2
  exit 1
else
  echo "Evidence directory writable: $evidence_dir"
  if [[ "${REQUIRE_EVIDENCE_RESTRICTIONS:-1}" == "1" ]]; then
    evidence_mode="$(stat -f '%Lp' "$evidence_dir" 2>/dev/null || stat -c '%a' "$evidence_dir" 2>/dev/null || true)"
    evidence_mode="${evidence_mode##*[^0-9]}"
    if [[ ! "$evidence_mode" =~ ^[0-7]{3,4}$ ]]; then
      echo "ERROR: cannot determine evidence directory permissions: $evidence_dir" >&2
      exit 1
    fi
    evidence_mode="${evidence_mode: -3}"
    if (( 8#$evidence_mode & 8#077 )); then
      echo "ERROR: evidence directory must not be group/world accessible (mode $evidence_mode): $evidence_dir" >&2
      exit 1
    fi
    echo "Evidence directory permissions restricted: $evidence_mode"
  fi
fi

if [[ "${RUN_BACKUP_TOOL_CHECK:-0}" == "1" ]]; then
  command -v pg_dump >/dev/null || { echo "ERROR: pg_dump is required" >&2; exit 1; }
  command -v pg_restore >/dev/null || { echo "ERROR: pg_restore is required" >&2; exit 1; }
  echo "Backup tools available; perform an actual backup/restore rehearsal separately."
fi

if [[ "${RUN_BACKUP_RESTORE_REHEARSAL:-0}" == "1" ]]; then
  echo "Running isolated backup/restore rehearsal..."
  PG_BIN="${PG_BIN:-}" scripts/procurement_backup_restore_rehearsal.sh
fi

echo "Procurement go-live preflight passed."
