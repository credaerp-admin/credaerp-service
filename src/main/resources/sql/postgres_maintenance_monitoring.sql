-- ArogyaPOS PostgreSQL bloat, vacuum, WAL, and wraparound monitoring.
-- Run as a PostgreSQL superuser or a role with pg_monitor privileges.

CREATE EXTENSION IF NOT EXISTS pg_stat_statements;

-- 1. Top SQL by total time.
SELECT
    calls,
    round(total_exec_time::numeric, 2) AS total_exec_ms,
    round(mean_exec_time::numeric, 2) AS mean_exec_ms,
    rows,
    shared_blks_hit,
    shared_blks_read,
    temp_blks_written,
    left(query, 500) AS query
FROM pg_stat_statements
ORDER BY total_exec_time DESC
LIMIT 25;

-- 2. Write-heavy tables and dead tuple pressure.
SELECT
    schemaname,
    relname,
    n_live_tup,
    n_dead_tup,
    round(100.0 * n_dead_tup / NULLIF(n_live_tup + n_dead_tup, 0), 2) AS dead_tuple_pct,
    n_tup_ins,
    n_tup_upd,
    n_tup_del,
    n_tup_hot_upd,
    round(100.0 * n_tup_hot_upd / NULLIF(n_tup_upd, 0), 2) AS hot_update_pct,
    last_vacuum,
    last_autovacuum,
    last_analyze,
    last_autoanalyze
FROM pg_stat_user_tables
ORDER BY n_dead_tup DESC
LIMIT 50;

-- 3. Approximate table bloat using planner statistics.
WITH constants AS (
    SELECT current_setting('block_size')::numeric AS bs
),
table_stats AS (
    SELECT
        schemaname,
        tablename,
        attname,
        n_distinct,
        correlation,
        null_frac,
        avg_width
    FROM pg_stats
    WHERE schemaname NOT IN ('pg_catalog', 'information_schema')
),
relation_sizes AS (
    SELECT
        n.nspname AS schemaname,
        c.relname AS tablename,
        c.reltuples,
        c.relpages,
        pg_table_size(c.oid) AS table_bytes
    FROM pg_class c
    JOIN pg_namespace n ON n.oid = c.relnamespace
    WHERE c.relkind = 'r'
      AND n.nspname NOT IN ('pg_catalog', 'information_schema')
),
widths AS (
    SELECT
        schemaname,
        tablename,
        SUM((1 - null_frac) * avg_width) AS data_width
    FROM table_stats
    GROUP BY schemaname, tablename
)
SELECT
    r.schemaname,
    r.tablename,
    pg_size_pretty(r.table_bytes) AS table_size,
    pg_size_pretty(GREATEST(r.table_bytes - ((r.reltuples * (COALESCE(w.data_width, 32) + 24))::bigint), 0)) AS approx_bloat,
    round(100.0 * GREATEST(r.table_bytes - ((r.reltuples * (COALESCE(w.data_width, 32) + 24))::bigint), 0) / NULLIF(r.table_bytes, 0), 2) AS approx_bloat_pct
FROM relation_sizes r
LEFT JOIN widths w ON w.schemaname = r.schemaname AND w.tablename = r.tablename
WHERE r.table_bytes > 10 * 1024 * 1024
ORDER BY approx_bloat_pct DESC NULLS LAST, r.table_bytes DESC;

-- 4. Index bloat and unused indexes.
SELECT
    schemaname,
    relname AS table_name,
    indexrelname AS index_name,
    idx_scan,
    pg_size_pretty(pg_relation_size(indexrelid)) AS index_size,
    pg_size_pretty(pg_relation_size(relid)) AS table_size
FROM pg_stat_user_indexes
WHERE idx_scan = 0
  AND pg_relation_size(indexrelid) > 10 * 1024 * 1024
ORDER BY pg_relation_size(indexrelid) DESC;

-- 5. Active vacuum/autovacuum progress.
SELECT
    p.pid,
    a.usename,
    a.query,
    p.datname,
    p.relid::regclass AS relation,
    p.phase,
    p.heap_blks_total,
    p.heap_blks_scanned,
    p.heap_blks_vacuumed,
    round(100.0 * p.heap_blks_scanned / NULLIF(p.heap_blks_total, 0), 2) AS scan_pct,
    p.index_vacuum_count,
    p.max_dead_tuples,
    p.num_dead_tuples
FROM pg_stat_progress_vacuum p
JOIN pg_stat_activity a ON a.pid = p.pid
ORDER BY p.heap_blks_total DESC;

-- 6. Tables due for vacuum soon.
SELECT
    schemaname,
    relname,
    n_live_tup,
    n_dead_tup,
    last_autovacuum,
    last_autoanalyze,
    autovacuum_count,
    autoanalyze_count
FROM pg_stat_user_tables
WHERE n_dead_tup > 5000
   OR n_dead_tup > n_live_tup * 0.05
ORDER BY n_dead_tup DESC;

-- 7. Transaction ID wraparound risk.
SELECT
    datname,
    age(datfrozenxid) AS xid_age,
    mxid_age(datminmxid) AS mxid_age,
    round(100.0 * age(datfrozenxid) / current_setting('autovacuum_freeze_max_age')::numeric, 2) AS xid_pct_of_limit
FROM pg_database
ORDER BY age(datfrozenxid) DESC;

-- 8. Relation-level freeze age.
SELECT
    n.nspname AS schema_name,
    c.relname AS relation_name,
    c.relkind,
    age(c.relfrozenxid) AS xid_age,
    mxid_age(c.relminmxid) AS mxid_age,
    pg_size_pretty(pg_total_relation_size(c.oid)) AS total_size
FROM pg_class c
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE c.relkind IN ('r', 'm', 't')
  AND n.nspname NOT IN ('pg_catalog', 'information_schema')
ORDER BY age(c.relfrozenxid) DESC
LIMIT 50;

-- 9. Checkpoint and WAL generation health.
SELECT
    checkpoints_timed,
    checkpoints_req,
    checkpoint_write_time,
    checkpoint_sync_time,
    buffers_checkpoint,
    buffers_clean,
    maxwritten_clean,
    buffers_backend,
    buffers_backend_fsync,
    buffers_alloc
FROM pg_stat_bgwriter;

SELECT
    pg_size_pretty(pg_wal_lsn_diff(pg_current_wal_lsn(), '0/0')) AS current_lsn_bytes,
    pg_current_wal_lsn() AS current_lsn,
    pg_walfile_name(pg_current_wal_lsn()) AS current_wal_file;

-- 10. Replication/archive readiness snapshot, matching V44.
SELECT
    current_setting('wal_level') AS wal_level,
    current_setting('archive_mode') AS archive_mode,
    current_setting('archive_command') AS archive_command,
    current_setting('max_wal_size') AS max_wal_size,
    current_setting('checkpoint_timeout') AS checkpoint_timeout,
    current_setting('checkpoint_completion_target') AS checkpoint_completion_target;
