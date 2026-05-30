-- Phase 8 observability and failure-detection SQL probes.
-- Export these through postgres_exporter custom queries or run as scheduled checks.

-- Slow queries from pg_stat_statements. Requires shared_preload_libraries = 'pg_stat_statements'.
SELECT
    queryid,
    calls,
    round(total_exec_time::numeric, 2) AS total_exec_ms,
    round(mean_exec_time::numeric, 2) AS mean_exec_ms,
    round(max_exec_time::numeric, 2) AS max_exec_ms,
    rows,
    left(regexp_replace(query, '\s+', ' ', 'g'), 300) AS sample_query
FROM pg_stat_statements
WHERE calls > 10
ORDER BY total_exec_time DESC
LIMIT 25;

-- Failed transaction and rollback rate by database.
SELECT
    datname,
    xact_commit,
    xact_rollback,
    round((xact_rollback::numeric / NULLIF(xact_commit + xact_rollback, 0)) * 100, 2) AS rollback_pct,
    deadlocks,
    conflicts,
    temp_files,
    temp_bytes
FROM pg_stat_database
WHERE datname = current_database();

-- GL drift: any row is an alert.
SELECT 'customer_balance_drift' AS check_name, count(*) AS finding_count
FROM v_customer_balance_drift
UNION ALL
SELECT 'vendor_balance_drift', count(*)
FROM v_vendor_balance_drift
UNION ALL
SELECT 'unbalanced_gl_voucher', count(*)
FROM (
    SELECT v.id
    FROM gl_voucher v
    JOIN gl_voucher_line l ON l.voucher_id = v.id AND l.tenant_id = v.tenant_id
    WHERE v.status = 'POSTED'
    GROUP BY v.id
    HAVING ABS(SUM(l.debit) - SUM(l.credit)) > 0.001
) x;

-- Orphan invoice detection.
SELECT 'sales_invoice_without_gl' AS check_name, count(*) AS finding_count
FROM sales_invoice si
WHERE COALESCE(upper(si.status), 'ACTIVE') <> 'CANCELLED'
  AND NOT EXISTS (
      SELECT 1
      FROM gl_voucher gv
      WHERE gv.tenant_id = si.tenant_id
        AND gv.source_module IN ('SALES', 'SALE', 'SALES_INVOICE')
        AND gv.source_id = si.id
  )
UNION ALL
SELECT 'purchase_invoice_without_gl', count(*)
FROM purchase_invoice pi
WHERE NOT EXISTS (
    SELECT 1
    FROM gl_voucher gv
    WHERE gv.tenant_id = pi.tenant_id
      AND gv.source_module IN ('PURCHASE', 'PURCHASE_INVOICE')
      AND gv.source_id = pi.id
);

-- Table and partition growth.
SELECT
    schemaname,
    relname,
    n_live_tup,
    n_dead_tup,
    pg_total_relation_size(relid) AS total_bytes,
    pg_relation_size(relid) AS heap_bytes,
    pg_indexes_size(relid) AS index_bytes,
    last_autovacuum,
    last_autoanalyze
FROM pg_stat_user_tables
ORDER BY pg_total_relation_size(relid) DESC
LIMIT 30;

-- Autovacuum lag and wraparound risk.
SELECT
    c.oid::regclass AS table_name,
    age(c.relfrozenxid) AS xid_age,
    s.n_dead_tup,
    s.last_autovacuum,
    now() - s.last_autovacuum AS autovacuum_lag
FROM pg_class c
JOIN pg_namespace n ON n.oid = c.relnamespace
LEFT JOIN pg_stat_user_tables s ON s.relid = c.oid
WHERE c.relkind IN ('r', 'p')
  AND n.nspname = 'public'
ORDER BY age(c.relfrozenxid) DESC
LIMIT 30;

-- Replication lag. Empty on standalone deployments.
SELECT
    application_name,
    client_addr,
    state,
    sync_state,
    pg_wal_lsn_diff(pg_current_wal_lsn(), replay_lsn) AS replay_lag_bytes,
    write_lag,
    flush_lag,
    replay_lag
FROM pg_stat_replication;

-- Connection pressure.
SELECT
    state,
    count(*) AS connections
FROM pg_stat_activity
WHERE datname = current_database()
GROUP BY state
ORDER BY connections DESC;

-- WAL growth.
SELECT
    pg_wal_lsn_diff(pg_current_wal_lsn(), '0/0') AS current_wal_lsn_bytes,
    archived_count,
    failed_count,
    last_archived_wal,
    last_failed_wal,
    last_failed_time
FROM pg_stat_archiver;
