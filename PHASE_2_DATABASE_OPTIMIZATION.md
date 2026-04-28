# 🚀 PHASE 2: DATABASE TIER OPTIMIZATION
## ArogyaPOS Performance Hardening - Implementation Guide

**Phase**: 2 of 6  
**Timeline**: May 1-2, 2026  
**Owner**: Database Administrator  
**Status**: READY TO EXECUTE  
**Financial Risk**: ZERO

---

## 📋 PHASE 2 OVERVIEW

### Objectives
✅ Verify all critical indexes exist  
✅ Update table statistics for query planner  
✅ Benchmark critical queries  
✅ Capture baseline performance metrics  
✅ Prepare for Phase 3 (Caching)

### Expected Outcomes
- 📊 Optimized query execution plans
- 📈 Baseline metrics captured
- ✅ Database ready for Phases 3-6

### Duration
- **Morning (9 AM - 12 PM)**: Index validation + backup
- **Afternoon (1 PM - 5 PM)**: ANALYZE + benchmarking

---

## 🔧 STEP-BY-STEP EXECUTION

### STEP 1: Database Review & Backup (9:00 AM - 9:30 AM)

#### Task 1.1: Verify Database Connection
```bash
# Test PostgreSQL connection
psql -h localhost -U postgres -d pos_database -c "SELECT version();"

# Expected output:
# PostgreSQL 14+ running on your system
```

#### Task 1.2: Create Full Backup
```bash
# Backup current database before ANY changes
pg_dump -h localhost -U postgres -d pos_database > /tmp/arogyapos_backup_$(date +%Y%m%d_%H%M%S).sql

# Verify backup
ls -lh /tmp/arogyapos_backup_*.sql
# Should show recent backup file

# Store backup location
echo "BACKUP LOCATION: /tmp/arogyapos_backup_YYYYMMDD_HHMMSS.sql"
```

### STEP 2: Execute DATABASE_OPTIMIZATION_SCRIPT.sql (9:30 AM - 12:00 PM)

#### Task 2.1: Run Phase 1 - Index Validation
```sql
-- Open psql and run:
psql -h localhost -U postgres -d pos_database

-- Check existing indexes
\d sales_invoice
-- Should show multiple indexes including:
-- - idx_sales_invoice_tenant_date
-- - idx_sales_invoice_tenant_date_status
-- - idx_sales_invoice_dashboard_v2

-- Count total indexes
SELECT COUNT(*) as total_indexes 
FROM pg_indexes 
WHERE schemaname = 'public';
-- Expected: 50+ indexes
```

#### Task 2.2: Run Phase 2 - Update Statistics
```sql
-- This updates query planner statistics
-- Run these ANALYZE commands (may take 5-10 minutes total)

ANALYZE sales_invoice;
ANALYZE sales_item;
ANALYZE purchase_invoice;
ANALYZE purchase_item;
ANALYZE item;
ANALYZE item_batch;
ANALYZE customer;
ANALYZE vendor;
ANALYZE tax;
ANALYZE sales_return;
ANALYZE purchase_return;

-- Verify completion
SELECT schemaname, tablename, last_vacuum, last_analyze 
FROM pg_stat_user_tables 
WHERE schemaname = 'public' 
LIMIT 10;
```

#### Task 2.3: Verify Index Coverage
```sql
-- Check if critical indexes exist
SELECT 
    schemaname,
    tablename,
    indexname,
    pg_size_pretty(pg_relation_size(indexrelid)) as size
FROM pg_indexes
WHERE schemaname = 'public'
  AND tablename IN ('sales_invoice', 'sales_item', 'purchase_invoice', 'item')
ORDER BY tablename, indexname
LIMIT 20;

-- Save output to: INDEX_VERIFICATION_REPORT.txt
```

---

### STEP 3: Benchmark Critical Queries (2:00 PM - 4:00 PM)

#### Task 3.1: Warmup Cache
```sql
-- Run query once to warm cache
SELECT COUNT(*) FROM sales_invoice;
SELECT COUNT(*) FROM sales_item;
SELECT COUNT(*) FROM purchase_invoice;
```

#### Task 3.2: Benchmark GSTR-1 Query
```sql
-- Run EXPLAIN ANALYZE to see execution plan and timing
EXPLAIN ANALYZE
SELECT si.invoice_no, si.invoice_date, c.gst_no, si.taxable_value,
       si.cgst_amount, si.sgst_amount, si.igst_amount
FROM sales_invoice si
JOIN customer c ON si.customer_id = c.id
WHERE si.invoice_date BETWEEN '2026-01-01' AND '2026-03-31'
  AND si.tenant_id = 1
  AND (si.status IS NULL OR si.status <> 'Cancelled')
ORDER BY si.invoice_date DESC
LIMIT 500;

-- Record output:
-- Execution Time: ___ ms
-- Planning Time: ___ ms
```

#### Task 3.3: Benchmark Dashboard Query
```sql
EXPLAIN ANALYZE
SELECT 
    SUM(si.net_amount) as total_sales,
    COUNT(*) as invoice_count,
    SUM(si.cgst_amount + si.sgst_amount + si.igst_amount) as total_tax
FROM sales_invoice si
WHERE si.invoice_date >= CURRENT_DATE
  AND si.tenant_id = 1
  AND (si.status IS NULL OR si.status <> 'Cancelled');

-- Record output:
-- Execution Time: ___ ms
-- Planning Time: ___ ms
```

#### Task 3.4: Benchmark Item Search
```sql
EXPLAIN ANALYZE
SELECT id, name, current_stock, mrp 
FROM item
WHERE name ILIKE '%Aspirin%'
  AND tenant_id = 1
  AND is_active = true
LIMIT 50;

-- Record output:
-- Execution Time: ___ ms
```

---

### STEP 4: Capture Baseline Metrics (4:00 PM - 5:00 PM)

#### Task 4.1: Export Financial Baseline
```sql
-- Query 1: Total Sales Summary
\o /tmp/BASELINE_SALES_SUMMARY.txt
SELECT 
    COUNT(*) as invoice_count,
    ROUND(SUM(COALESCE(net_amount, 0)), 2) as total_net_amount,
    ROUND(SUM(COALESCE(cgst_amount, 0)), 2) as total_cgst,
    ROUND(SUM(COALESCE(sgst_amount, 0)), 2) as total_sgst,
    ROUND(SUM(COALESCE(igst_amount, 0)), 2) as total_igst,
    ROUND(SUM(COALESCE(cgst_amount + sgst_amount + igst_amount, 0)), 2) as total_tax,
    MIN(invoice_date) as first_invoice,
    MAX(invoice_date) as last_invoice
FROM sales_invoice
WHERE invoice_date BETWEEN '2026-01-01' AND '2026-03-31'
  AND tenant_id = 1;

-- Query 2: Purchase Summary  
SELECT 
    COUNT(*) as invoice_count,
    ROUND(SUM(COALESCE(net_amount, 0)), 2) as total_purchase_net,
    ROUND(SUM(COALESCE(cgst_amount, 0)), 2) as purchase_cgst,
    ROUND(SUM(COALESCE(sgst_amount, 0)), 2) as purchase_sgst,
    ROUND(SUM(COALESCE(igst_amount, 0)), 2) as purchase_igst
FROM purchase_invoice
WHERE invoice_date BETWEEN '2026-01-01' AND '2026-03-31'
  AND tenant_id = 1;

\o
```

#### Task 4.2: Document Database Health
```sql
-- Database Size
SELECT pg_size_pretty(pg_database_size(current_database())) as db_size;

-- Table Sizes
\o /tmp/BASELINE_TABLE_SIZES.txt
SELECT 
    schemaname,
    tablename,
    pg_size_pretty(pg_total_relation_size(schemaname||'.'||tablename)) as size
FROM pg_tables
WHERE schemaname = 'public'
ORDER BY pg_total_relation_size(schemaname||'.'||tablename) DESC
LIMIT 10;
\o
```

#### Task 4.3: Create Summary Report
```
BASELINE METRICS - PHASE 2 COMPLETE
====================================

Date: [TODAY'S DATE]
Time: [CURRENT TIME]

DATABASE HEALTH:
  Total Size: [FROM QUERY]
  Table Count: [FROM QUERY]
  Index Count: [FROM QUERY]

FINANCIAL BASELINE (Jan-Mar 2026):
  Total Sales Invoices: [FROM QUERY]
  Total Sales Amount: ₹[FROM QUERY]
  Total CGST: ₹[FROM QUERY]
  Total SGST: ₹[FROM QUERY]
  Total IGST: ₹[FROM QUERY]
  Total Tax: ₹[FROM QUERY]

  Total Purchase Invoices: [FROM QUERY]
  Total Purchase Amount: ₹[FROM QUERY]
  Purchase CGST: ₹[FROM QUERY]
  Purchase SGST: ₹[FROM QUERY]
  Purchase IGST: ₹[FROM QUERY]

PERFORMANCE BASELINE:
  GSTR-1 Query: ___ ms (execution time)
  Dashboard Query: ___ ms (execution time)
  Item Search Query: ___ ms (execution time)

INDEXES VERIFIED:
  ✅ sales_invoice indexes
  ✅ purchase_invoice indexes
  ✅ item indexes
  ✅ search indexes

STATISTICS UPDATED:
  ✅ ANALYZE completed on all tables

STATUS: PHASE 2 COMPLETE ✅
PASSED TO: Phase 3 (Caching Implementation)
```

---

## ✅ PHASE 2 COMPLETION CHECKLIST

### Database Admin Tasks
- [ ] Database backup created & verified
- [ ] All indexes confirmed to exist
- [ ] ANALYZE completed on all tables
- [ ] Critical queries benchmarked
- [ ] Financial baseline exported
- [ ] Performance metrics documented
- [ ] Database health verified

### Deliverables
- [ ] BASELINE_SALES_SUMMARY.txt
- [ ] BASELINE_TABLE_SIZES.txt
- [ ] BASELINE_PERFORMANCE_METRICS.txt
- [ ] Phase 2 Summary Report
- [ ] Backup file(s) stored safely

### Approval Gate
- [ ] QA Lead: Baseline metrics verified
- [ ] Architect: Database ready
- [ ] Team: Ready for Phase 3

---

## 🎯 SUCCESS CRITERIA

✅ **All of these must be true:**
- Database compiles and executes without error
- All indexes verified to exist
- ANALYZE completed successfully
- All 3 critical queries executed successfully
- Baseline metrics captured cleanly
- Financial totals match expected values
- Database stable and responsive

---

## 🚨 TROUBLESHOOTING

### Issue: "Index not found"
**Solution**: Run `CREATE INDEX IF NOT EXISTS idx_name ON table(...)`

### Issue: "ANALYZE taking too long"
**Solution**: Run in background with `ANALYZE table_name;` one at a time

### Issue: "Connection refused"
**Solution**: Check PostgreSQL is running: `systemctl status postgresql`

### Issue: "Permission denied"
**Solution**: Verify user has superuser privileges: `ALTER USER postgres WITH SUPERUSER;`

---

## 📞 NEXT STEPS

✅ **When Phase 2 Complete:**
1. Save all output files to project folder
2. Send summary report to QA Lead
3. Wait for QA baseline verification
4. Proceed to Phase 3 (May 3, 2026)

---

*Phase 2 Implementation Guide v1.0*  
*Database Tier Optimization | May 1-2, 2026*

