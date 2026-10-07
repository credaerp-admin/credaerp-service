# CredaERP Monitoring & Alerting Handbook
**Version:** 1.0.0  
**Date:** 2026-05-30  
**Owner:** SRE Lead & DevOps Engineering  
**Target Audience:** DBAs, System Administrators, Support Engineers

---

## 1. Monitoring Architecture

CredaERP uses a layered monitoring approach for the standalone offline retail deployment:

```
Application Layer
  └── ApplicationHealthMonitor.java
        ├── Slow query detection (> 1000ms threshold)
        ├── Connection leak tracking (leakDetectionThreshold = 60s)
        └── Transaction failure logging

Database Layer
  └── PostgreSQL pg_stat_* views
        ├── pg_stat_activity     (active queries)
        ├── pg_stat_user_tables  (autovacuum, dead tuples)
        ├── pg_stat_user_indexes (index scan counts)
        └── pg_stat_bgwriter     (checkpoint efficiency)

Business Logic Layer
  └── gl_posting_failure table   (unresolved GL events)
  └── audit_log hash chain       (tamper detection)
  └── day_closure integrity      (shift reconciliation)
```

---

## 2. Alert Thresholds Reference Table

| Category | Metric | Warning | Critical | Action |
|---|---|---|---|---|
| **GL Integrity** | Unresolved GL failures | > 0 for > 5 min | > 0 at day closure | Retry or escalate immediately |
| **Accounting** | Trial Balance imbalance | Any amount | Any amount | CRITICAL — immediate escalation |
| **Audit** | Hash chain break | — | Any break | Security incident |
| **Database** | Dead tuple % per table | > 5% | > 15% | Run `VACUUM ANALYZE` |
| **Database** | Connection pool active% | > 80% for 5 min | > 95% | Terminate long queries |
| **Disk** | Free disk space | < 20 GB | < 5 GB | Archive old logs; expand disk |
| **WAL** | WAL free space | < 25% of max_wal_size | < 15% | Investigate bloat |
| **Query** | Slow query duration | > 1,000 ms | > 10,000 ms | Review query plan |
| **Application** | JVM heap usage | > 75% | > 90% | Increase `-Xmx` |
| **Backup** | Last backup age | > 24 hours | > 48 hours | Trigger manual backup |

---

## 3. Key Monitoring SQL Queries

### 3.1 GL Posting Failures (Run Daily)
```sql
-- Must return 0 at all times during business hours
SELECT COUNT(*) AS unresolved_gl_failures,
       MIN(created_at) AS oldest_failure
FROM gl_posting_failure
WHERE resolved = false;
```

### 3.2 Trial Balance Health (Run at Day Closure)
```sql
WITH account_totals AS (
    SELECT
        l.account_id,
        SUM(l.debit_amount) AS total_debit,
        SUM(l.credit_amount) AS total_credit
    FROM gl_voucher v
    JOIN gl_voucher_line l ON l.voucher_id = v.id
    WHERE v.tenant_id = 1 AND v.status = 'POSTED'
    GROUP BY l.account_id
)
SELECT
    SUM(total_debit) AS grand_total_debit,
    SUM(total_credit) AS grand_total_credit,
    ABS(SUM(total_debit) - SUM(total_credit)) AS imbalance
FROM account_totals;
-- imbalance must be < 0.01
```

### 3.3 Slow Queries (Run Weekly)
```sql
-- Requires pg_stat_statements extension (enable in postgresql.conf)
SELECT
    calls,
    ROUND(total_exec_time::numeric / calls, 2) AS avg_ms,
    ROUND(max_exec_time::numeric, 2) AS max_ms,
    LEFT(query, 120) AS query_snippet
FROM pg_stat_statements
WHERE calls > 10 AND total_exec_time / calls > 500
ORDER BY total_exec_time / calls DESC
LIMIT 15;
```

### 3.4 Active Connections & Blocking Queries
```sql
SELECT
    pid, usename, state,
    wait_event_type, wait_event,
    NOW() - query_start AS duration,
    LEFT(query, 100) AS query
FROM pg_stat_activity
WHERE datname = 'pos_db' AND state != 'idle'
ORDER BY duration DESC NULLS LAST;
```

### 3.5 Table Bloat & Autovacuum Status
```sql
SELECT
    relname AS table_name,
    n_dead_tup AS dead_tuples,
    ROUND(100.0 * n_dead_tup / NULLIF(n_live_tup + n_dead_tup, 0), 2) AS dead_pct,
    last_autovacuum,
    last_autoanalyze
FROM pg_stat_user_tables
ORDER BY n_dead_tup DESC
LIMIT 10;
```

### 3.6 Disk Space Check
```sql
-- PostgreSQL data directory size
SELECT pg_size_pretty(pg_database_size('pos_db')) AS database_size;

-- WAL directory size (requires superuser)
SELECT pg_size_pretty(sum(size)) AS wal_size
FROM pg_ls_waldir();
```

### 3.7 Backup Age Verification
```sql
-- Verify the last backup metadata (if using automated backup service)
SELECT setting_key, setting_value, updated_at
FROM app_settings
WHERE setting_key = 'last_backup_timestamp';
```

### 3.8 Audit Hash Chain Verification
```sql
-- Run weekly; returns rows only if tamper detected
SELECT * FROM fn_verify_audit_chain_enterprise();
-- Expected: 0 rows returned
```

---

## 4. Application Log Monitoring

### 4.1 Log File Location
```
macOS/Linux: ~/CredaERP/logs/pos-application.log
Windows:     %USERPROFILE%\CredaERP\logs\pos-application.log
```

### 4.2 Critical Log Patterns to Alert On
```bash
# GL failure
grep -i "gl_posting_failure\|GL posting failed\|STRICT_ACCOUNTING" pos-application.log

# OutOfMemoryError
grep -i "OutOfMemoryError\|Java heap space" pos-application.log

# Connection issues
grep -i "HikariPool\|Connection is not available\|Connection timeout" pos-application.log

# Hash chain tamper
grep -i "audit.*tamper\|hash.*chain\|chain.*break" pos-application.log

# Slow queries (logged by ApplicationHealthMonitor at WARN level)
grep -i "slow query\|query.*exceeded.*1000" pos-application.log
```

### 4.3 Log Rotation (Recommended Setup)
```bash
# macOS/Linux — add to crontab (daily at midnight)
0 0 * * * find ~/CredaERP/logs -name "*.log" -mtime +7 -exec gzip {} \;
0 0 * * * find ~/CredaERP/logs -name "*.log.gz" -mtime +30 -delete
```

---

## 5. Health Check Script (Support Tool)

Save this as `scripts/health_check.sh` and run it daily or during support calls:

```bash
#!/bin/bash
# CredaERP Quick Health Check Script
# Usage: ./scripts/health_check.sh

PGHOST=localhost
PGPORT=5432
PGUSER=pos_user
PGDATABASE=pos_db
PGPASSWORD=<pos_password>

export PGPASSWORD

echo "===== CredaERP Health Check $(date) ====="

echo ""
echo "--- 1. Database Connection ---"
psql -h $PGHOST -p $PGPORT -U $PGUSER -d $PGDATABASE -c "SELECT 'DB OK' AS status;" -t

echo ""
echo "--- 2. Database Size ---"
psql -h $PGHOST -p $PGPORT -U $PGUSER -d $PGDATABASE \
  -c "SELECT pg_size_pretty(pg_database_size('$PGDATABASE')) AS db_size;" -t

echo ""
echo "--- 3. GL Posting Failures ---"
psql -h $PGHOST -p $PGPORT -U $PGUSER -d $PGDATABASE \
  -c "SELECT COUNT(*) AS unresolved_gl_failures FROM gl_posting_failure WHERE resolved = false;" -t

echo ""
echo "--- 4. Audit Chain Integrity ---"
psql -h $PGHOST -p $PGPORT -U $PGUSER -d $PGDATABASE \
  -c "SELECT COUNT(*) AS chain_breaks FROM fn_verify_audit_chain_enterprise();" -t

echo ""
echo "--- 5. Top Dead Tuple Tables ---"
psql -h $PGHOST -p $PGPORT -U $PGUSER -d $PGDATABASE \
  -c "SELECT relname, n_dead_tup FROM pg_stat_user_tables ORDER BY n_dead_tup DESC LIMIT 5;" -t

echo ""
echo "===== Health Check Complete ====="
```
