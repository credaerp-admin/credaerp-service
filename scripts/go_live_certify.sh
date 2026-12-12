#!/usr/bin/env bash
# ==============================================================================
# CredaERP / CredaERP go-live certification runner
#
# Produces local evidence for release review, then runs the PostgreSQL fail-closed
# certification gate when RUN_DB_GATE=1.
#
# Required for DB gate:
#   TENANT_ID=1 PGHOST=localhost PGPORT=5432 PGDATABASE=pos_db PGUSER=tillio_app
#   PGPASSWORD=... bash scripts/go_live_certify.sh
# ==============================================================================

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${ROOT_DIR}"

TENANT_ID="${TENANT_ID:-1}"
CERTIFICATION_PROFILE="${CERTIFICATION_PROFILE:-retail_single_till}"
RUN_MAVEN="${RUN_MAVEN:-1}"
RUN_FOCUSED_TESTS="${RUN_FOCUSED_TESTS:-1}"
RUN_FULL_TESTS="${RUN_FULL_TESTS:-0}"
RUN_STATIC_SCAN="${RUN_STATIC_SCAN:-1}"
RUN_DB_GATE="${RUN_DB_GATE:-1}"
PSQL_BIN="${PSQL_BIN:-psql}"
MVN_BIN="${MVN_BIN:-mvn}"

STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
EVIDENCE_DIR="${EVIDENCE_DIR:-${ROOT_DIR}/build/go-live-certification/${STAMP}}"
mkdir -p "${EVIDENCE_DIR}"

log() {
    printf '[%s] %s\n' "$(date -u +%H:%M:%S)" "$*"
}

run_and_capture() {
    local name="$1"
    shift
    local outfile="${EVIDENCE_DIR}/${name}.log"
    log "RUN ${name}"
    if "$@" >"${outfile}" 2>&1; then
        log "PASS ${name}"
    else
        local rc=$?
        log "FAIL ${name} (exit ${rc}); see ${outfile}"
        tail -n 80 "${outfile}" || true
        exit "${rc}"
    fi
}

write_manifest() {
    {
        echo "CredaERP / CredaERP go-live certification evidence"
        echo "timestamp_utc=${STAMP}"
        echo "root_dir=${ROOT_DIR}"
        echo "tenant_id=${TENANT_ID}"
        echo "certification_profile=${CERTIFICATION_PROFILE}"
        echo "run_maven=${RUN_MAVEN}"
        echo "run_focused_tests=${RUN_FOCUSED_TESTS}"
        echo "run_full_tests=${RUN_FULL_TESTS}"
        echo "run_static_scan=${RUN_STATIC_SCAN}"
        echo "run_db_gate=${RUN_DB_GATE}"
        echo "java_home=${JAVA_HOME:-}"
        echo "pg_host=${PGHOST:-localhost}"
        echo "pg_port=${PGPORT:-5432}"
        echo "pg_database=${PGDATABASE:-pos_db}"
        echo "pg_user=${PGUSER:-}"
        git rev-parse --show-toplevel 2>/dev/null | sed 's/^/git_root=/' || true
        git rev-parse HEAD 2>/dev/null | sed 's/^/git_head=/' || true
        git status --short 2>/dev/null || true
    } >"${EVIDENCE_DIR}/manifest.txt"
}

write_manifest

if [[ "${RUN_MAVEN}" == "1" ]]; then
    run_and_capture "mvn_compile" "${MVN_BIN}" -q -DskipTests compile
    run_and_capture "mvn_test_compile" "${MVN_BIN}" -q -DskipTests test-compile
fi

if [[ "${RUN_FOCUSED_TESTS}" == "1" ]]; then
    run_and_capture "mvn_focused_enterprise_tests" "${MVN_BIN}" -q \
        -Dtest=TenantContextTest,SessionManagerTest,ScheduledDrugRegisterServiceTest test
fi

if [[ "${RUN_FULL_TESTS}" == "1" ]]; then
    run_and_capture "mvn_full_tests" "${MVN_BIN}" -q test
fi

if [[ "${RUN_STATIC_SCAN}" == "1" ]]; then
    STATIC_LOG="${EVIDENCE_DIR}/static_release_scan.log"
    STATIC_PATTERN='WHERE[[:space:]]+tenant_id[[:space:]]*=[[:space:]]*1|JOIN[[:space:]]+[^[:space:]]+[[:space:]]+[^[:alnum:]_]*tenant_id[[:space:]]*=[[:space:]]*1|fn_verify_audit_chain_enterprise\(1|fn_run_nightly_forensic_integrity_checks\(1|falling back to timestamp|GREATEST\(0, current_stock|BackgroundTaskManager\.submit|calculateHash|getLatestHash|ON CONFLICT \(name\)'
    SCAN_PATHS=(
        "src/main/java/com/saitech/pos"
        "src/main/resources/sql"
        "src/main/resources/db/migration/V49__enterprise_forensic_immutability.sql"
        "src/main/resources/db/migration/V50__banking_grade_accounting_and_audit_chain.sql"
        "src/main/resources/db/migration/V53__tenant_rls_and_flyway_owned_catalog_indexes.sql"
        "src/main/resources/db/migration/V54__pharmacy_prescription_and_refill_enforcement.sql"
        "src/main/resources/db/migration/V55__strict_tenant_binding_and_audit_hash_v2.sql"
        "src/main/resources/db/migration/V56__least_privilege_roles_pgaudit_and_rls_operations.sql"
    )
    log "RUN static_release_scan"
    set +e
    rg -n "${STATIC_PATTERN}" "${SCAN_PATHS[@]}" >"${STATIC_LOG}" 2>&1
    scan_rc=$?
    set -e
    if [[ "${scan_rc}" -eq 0 ]]; then
        log "FAIL static_release_scan; forbidden patterns found"
        cat "${STATIC_LOG}"
        exit 20
    elif [[ "${scan_rc}" -eq 1 ]]; then
        log "PASS static_release_scan"
    else
        log "FAIL static_release_scan (rg exit ${scan_rc})"
        cat "${STATIC_LOG}" || true
        exit "${scan_rc}"
    fi
fi

if [[ "${RUN_DB_GATE}" == "1" ]]; then
    run_and_capture "db_go_live_certification" "${PSQL_BIN}" \
        -v "tenant_id=${TENANT_ID}" \
        -v "certification_profile=${CERTIFICATION_PROFILE}" \
        -f "src/main/resources/sql/go_live_certification.sql"
fi

log "GO-LIVE CERTIFICATION RUN COMPLETE"
log "Evidence directory: ${EVIDENCE_DIR}"
