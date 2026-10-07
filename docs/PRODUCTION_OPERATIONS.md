# CredaERP Production Operations Handbook
**Version:** 1.1.0  
**Date:** 2026-05-30  
**Owner:** Database Architect & SRE Lead  
**Target Audience:** DBAs, DevOps Engineers, System Administrators

---

## 1. Daily Operations Checklist

Run these checks at the start of each operational day:

```sql
-- 1. Check for unresolved GL posting failures
SELECT COUNT(*) AS unresolved_gl_failures
FROM gl_posting_failure
WHERE resolved = false;
-- Expected: 0. Any value > 0 is CRITICAL.

-- 2. Verify audit hash chain integrity
SELECT fn_verify_audit_chain_enterprise();
-- Expected: returns 0 rows (no chain breaks).

-- 3. Check for unbalanced GL vouchers
SELECT COUNT(*) AS unbalanced_vouchers
FROM gl_voucher
WHERE ABS(total_debit - total_credit) > 0.0001
  AND status = 'POSTED';
-- Expected: 0.

-- 4. Confirm last backup succeeded (check backup file timestamp)
-- Windows: dir /O:-D D:\CredaERPBackups\*.dump | head -3
-- macOS:   ls -lt ~/CredaERPBackups/*.dump | head -3

-- 5. Confirm disk space available
-- PostgreSQL data directory (inside ~/CredaERP/data/pgdata) must have > 20 GB free
```

---

## 2. Autovacuum Strategy & Monitoring

PostgreSQL's autovacuum is critical for maintaining query performance on high-churn tables such as `sales_invoice`, `inventory_ledger`, and `gl_voucher`.

### 2.1 Verify Autovacuum is Active
```sql
SHOW autovacuum;
-- Expected: on
```

### 2.2 Monitor Dead Tuple Accumulation
```sql
SELECT
    schemaname,
    relname AS table_name,
    n_dead_tup AS dead_tuples,
    n_live_tup AS live_tuples,
    ROUND(100.0 * n_dead_tup / NULLIF(n_live_tup + n_dead_tup, 0), 2) AS dead_pct,
    last_autovacuum,
    last_autoanalyze
FROM pg_stat_user_tables
WHERE n_dead_tup > 1000
ORDER BY n_dead_tup DESC;
```

**Action Thresholds:**
| Dead Tuple % | Action |
|---|---|
| < 5% | Normal — autovacuum managing |
| 5%–15% | Monitor — autovacuum may be lagging |
| > 15% | ALERT — trigger manual `VACUUM ANALYZE` |
| > 25% | CRITICAL — investigate autovacuum configuration |

### 2.3 Manual Vacuum for Hot Tables
```sql
-- Non-locking vacuum + statistics update
VACUUM (VERBOSE, ANALYZE) sales_invoice;
VACUUM (VERBOSE, ANALYZE) inventory_ledger;
VACUUM (VERBOSE, ANALYZE) gl_voucher;
VACUUM (VERBOSE, ANALYZE) gl_voucher_line;
VACUUM (VERBOSE, ANALYZE) audit_log;
```

### 2.4 Production Autovacuum Config (Written by PostgresManager)
```ini
autovacuum_vacuum_scale_factor = 0.1      # Vacuum when 10% rows are dead
autovacuum_analyze_scale_factor = 0.05    # Analyze when 5% rows changed
autovacuum_vacuum_cost_delay = 2ms        # Reduce vacuum I/O throttling
autovacuum_max_workers = 3                # Allow parallel autovacuum workers
```

---

## 3. Index Maintenance Strategy

### 3.1 Detect Bloated Indexes
```sql
SELECT
    schemaname || '.' || tablename AS table,
    indexname,
    pg_size_pretty(pg_relation_size(indexrelid)) AS index_size,
    idx_scan AS scans_since_startup,
    idx_tup_read AS tuples_read
FROM pg_stat_user_indexes
WHERE pg_relation_size(indexrelid) > 10 * 1024 * 1024  -- Indexes > 10 MB
ORDER BY pg_relation_size(indexrelid) DESC;
```

### 3.2 Detect Unused Indexes
```sql
-- Indexes that have NEVER been scanned since the last statistics reset
SELECT
    schemaname || '.' || relname AS table,
    indexrelname AS index_name,
    pg_size_pretty(pg_relation_size(indexrelid)) AS wasted_size
FROM pg_stat_user_indexes
WHERE idx_scan = 0
  AND indisprimary = false
ORDER BY pg_relation_size(indexrelid) DESC;
```

> [!WARNING]
> Never drop an index without confirming it is unused across all code paths, including background schedulers and report DAOs.

### 3.3 Rebuild Fragmented Indexes Concurrently
```sql
-- CONCURRENTLY means no table lock — safe on production
REINDEX INDEX CONCURRENTLY idx_sales_invoice_tenant_date;
REINDEX INDEX CONCURRENTLY idx_inventory_ledger_tenant;
REINDEX INDEX CONCURRENTLY idx_gl_voucher_tenant_date;
```

---

## 4. WAL & Checkpoint Monitoring

### 4.1 Check WAL Directory Disk Usage
```bash
# macOS/Linux
du -sh $(psql -h 127.0.0.1 -p 5432 -U postgres -t -c "SHOW data_directory;" | xargs)/pg_wal

# Alert threshold: > 75% of max_wal_size is in use
```

### 4.2 Force Checkpoint (maintenance window only)
```sql
CHECKPOINT;
```

---

## 5. Storage Growth Forecasting

### 5.1 Database Size Tracking
```sql
-- Overall database size
SELECT pg_size_pretty(pg_database_size('pos_db')) AS total_db_size;

-- Per-table size breakdown
SELECT
    schemaname || '.' || tablename AS table_name,
    pg_size_pretty(pg_total_relation_size(schemaname || '.' || tablename)) AS total_size,
    pg_size_pretty(pg_relation_size(schemaname || '.' || tablename)) AS table_size,
    pg_size_pretty(
        pg_total_relation_size(schemaname || '.' || tablename) -
        pg_relation_size(schemaname || '.' || tablename)
    ) AS index_size
FROM pg_tables
WHERE schemaname = 'public'
ORDER BY pg_total_relation_size(schemaname || '.' || tablename) DESC
LIMIT 20;
```

### 5.2 Expected Growth Benchmarks

| Table | Rows/Year (Typical Store) | Size/Year |
|---|---|---|
| `sales_invoice` | ~15,000 | ~10 MB |
| `sales_item` | ~75,000 | ~50 MB |
| `inventory_ledger` | ~90,000 | ~70 MB |
| `gl_voucher` | ~20,000 | ~15 MB |
| `gl_voucher_line` | ~80,000 | ~60 MB |
| `audit_log` | ~150,000 | ~120 MB |
| **Total/Year (estimate)** | | **~400 MB** |

A 120 GB SSD can comfortably hold **25+ years** of store data.

---

## 6. Quarterly & Year-End Maintenance

### 6.1 Quarterly Checklist
- [ ] Run the DR Drill (see `HA_DR_RUNBOOK.md`)
- [ ] Check unused indexes and evaluate dropping
- [ ] Review slow query indicators
- [ ] Verify autovacuum has not lagged on any large table
- [ ] Rotate application log files:
  ```bash
  # Compress logs older than 30 days
  find ~/CredaERP/logs -name "*.log" -mtime +30 -exec gzip {} \;
  ```

### 6.2 Year-End Checklist
- [ ] **GST Filing Checklist:**
  - Verify GSTR-1 filed for all 12 months
  - Verify GSTR-3B filed for all 12 months
  - Export Annual GST reconciliation report
  - Export HSN summary for GSTR-9 annual return

- [ ] **Accounting Year-End:**
  - Run Day Closure for March 31st
  - Navigate to Accounting → Year-End → Close Financial Year
  - Verify Trial Balance at March 31st = 0 net P&L adjustment
  - Export Balance Sheet and P&L PDF
  - Archive reports to a locked folder

- [ ] **Database Year-End:**
  - Take a full `pg_dump` labelled `year_end_FY2025-26.dump`
  - Copy to external USB and cloud drive
  - Keep this archive for minimum 7 years (as per GST audit requirements)

### 6.3 PostgreSQL Bloat Control
```sql
-- Reclaim bloat from frequently updated tables after year-end
VACUUM FULL ANALYZE sales_invoice;     -- Takes ACCESS EXCLUSIVE lock — maintenance window only
VACUUM FULL ANALYZE inventory_ledger;
VACUUM FULL ANALYZE gl_voucher;
VACUUM FULL ANALYZE audit_log;
```

> [!WARNING]
> `VACUUM FULL` takes an exclusive lock and blocks all queries. Only run during a confirmed maintenance window (e.g., after year-end with no active users).
