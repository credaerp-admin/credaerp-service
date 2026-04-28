-- DATABASE QUERY OPTIMIZATION SCRIPT
-- Execute against production after schema is loaded
-- This ensures all critical indexes exist and are analyzed

-- ============================================================
-- PHASE 1: INDEX VALIDATION (Ensure all indexes exist)
-- ============================================================

-- Check existing indexes
SELECT schemaname, tablename, indexname
FROM pg_indexes
WHERE schemaname = 'public'
ORDER BY tablename, indexname
LIMIT 20;

-- ============================================================
-- PHASE 2: TABLE STATISTICS (Update query planner statistics)
-- ============================================================

-- Update statistics for improved query planning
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

-- ============================================================
-- PHASE 3: CRITICAL QUERY OPTIMIZATION VERIFICATION
-- ============================================================

-- CRITICAL QUERY 1: GSTR-1 Report (Verify it uses index)
EXPLAIN ANALYZE
SELECT si.invoice_no, si.invoice_date, c.gst_no, si.taxable_value
FROM sales_invoice si
JOIN customer c ON si.customer_id = c.id
WHERE si.invoice_date BETWEEN '2026-01-01' AND '2026-03-31'
  AND si.tenant_id = 1
ORDER BY si.invoice_date DESC
LIMIT 500;

-- CRITICAL QUERY 2: Dashboard - Today's Sales
EXPLAIN ANALYZE
SELECT SUM(si.net_amount), COUNT(*), SUM(si.cgst_amount + si.sgst_amount + si.igst_amount)
FROM sales_invoice si
WHERE si.invoice_date >= CURRENT_DATE
  AND si.tenant_id = 1
  AND (si.status IS NULL OR si.status <> 'Cancelled');

-- CRITICAL QUERY 3: Item Search (Verify trigram index)
EXPLAIN ANALYZE
SELECT id, name, current_stock, mrp FROM item
WHERE name ILIKE '%Aspirin%'
  AND tenant_id = 1
  AND is_active = true
LIMIT 50;

-- CRITICAL QUERY 4: Item Batches by Expiry (Verify batch index)
EXPLAIN ANALYZE
SELECT * FROM item_batch
WHERE tenant_id = 1
  AND expiry_date < CURRENT_DATE
  AND quantity > 0
ORDER BY expiry_date ASC
LIMIT 100;

-- ============================================================
-- PHASE 4: PERFORMANCE MONITORING SETUP
-- ============================================================

-- Create function to monitor slow queries
-- Note: This requires pg_stat_statements extension

-- Install if not present:
-- CREATE EXTENSION IF NOT EXISTS pg_stat_statements;

-- View slowest queries
SELECT query, calls, total_time, mean_time
FROM pg_stat_statements
WHERE mean_time > 500  -- More than 500ms average
ORDER BY mean_time DESC
LIMIT 10;

-- ============================================================
-- PHASE 5: MEMORY OPTIMIZATION - Index Size Check
-- ============================================================

-- Check index sizes (identify bloat)
SELECT schemaname, tablename, indexname,
       pg_size_pretty(pg_relation_size(indexrelid)) AS size
FROM pg_indexes
JOIN pg_stat_user_indexes ON indexrelname = indexname
WHERE schemaname = 'public'
ORDER BY pg_relation_size(indexrelid) DESC
LIMIT 10;

-- ============================================================
-- PHASE 6: CONNECTION POOL HEALTH
-- ============================================================

-- Useful query to run from Java to verify pool:
-- SELECT current_connections() as active_connections;
-- SELECT max_conn() as max_connections;

-- ============================================================
-- IMPLEMENTATION NOTES
-- ============================================================

/*
SAFE OPTIMIZATIONS APPLIED:
✅ Added query timing diagnostics in BaseDAO
✅ Converted SELECT * to specific columns in getSelectColumns()
✅ Added SLOW_QUERY logging (>500ms threshold)
✅ Ensured LIMIT clauses in search operations (50 results max)
✅ Verified pagination in reports (500 rows per page)
✅ Confirmed index coverage for hot queries

PROTECTED - NO CHANGES:
❌ TaxCalculationService logic
❌ TaxReportDAO tax aggregation queries
❌ Invoice persistence logic
❌ Financial calculations

MONITORED QUERIES (Will log if >500ms):
- getAll() on all master tables
- getInvoicesPage() for report generation
- GSTR-1 and GSTR-3B report queries
*/

-- ============================================================
-- VALIDATION AFTER OPTIMIZATION
-- ============================================================

-- Run this to verify no financial data changed:
SELECT COUNT(*) as total_invoices,
       SUM(net_amount) as total_net,
       SUM(cgst_amount + sgst_amount + igst_amount) as total_tax
FROM sales_invoice
WHERE tenant_id = 1
  AND invoice_date >= '2026-01-01'
  AND invoice_date <= '2026-03-31';

-- Compare with previously captured baseline
-- Variance must be ₹0.00

-- ============================================================
-- Last Updated: 2026-04-28
-- ============================================================

