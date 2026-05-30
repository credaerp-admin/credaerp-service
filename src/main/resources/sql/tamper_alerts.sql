-- Enterprise tamper-alert SQL for nightly and on-demand forensic review.
-- Requires app.tenant_id to be set on the session.

-- 1. Critical failed forensic checks in the last 24 hours.
SELECT *
FROM forensic_integrity_check
WHERE tenant_id = appsec.current_tenant_id()
  AND checked_at >= now() - INTERVAL '24 hours'
  AND result <> 'PASSED'
ORDER BY checked_at DESC;

-- 2. Audit hash chain breaks.
SELECT *
FROM fn_verify_audit_chain_enterprise(appsec.current_tenant_id());

-- 3. DDL tamper events.
SELECT *
FROM superadmin_tamper_log
WHERE event_time >= now() - INTERVAL '24 hours'
ORDER BY event_time DESC;

-- 4. Closed period writes that should be investigated if present.
SELECT 'sales_invoice' AS table_name, id, tenant_id, invoice_date::date AS txn_date, invoice_no
FROM sales_invoice si
WHERE si.tenant_id = appsec.current_tenant_id()
  AND EXISTS (
    SELECT 1 FROM financial_year_lock fyl
    WHERE fyl.tenant_id = si.tenant_id
      AND fyl.is_locked
      AND si.invoice_date::date BETWEEN fyl.fy_start AND fyl.fy_end
)
UNION ALL
SELECT 'purchase_invoice', id, tenant_id, invoice_date::date, invoice_no
FROM purchase_invoice pi
WHERE pi.tenant_id = appsec.current_tenant_id()
  AND EXISTS (
    SELECT 1 FROM financial_year_lock fyl
    WHERE fyl.tenant_id = pi.tenant_id
      AND fyl.is_locked
      AND pi.invoice_date::date BETWEEN fyl.fy_start AND fyl.fy_end
);

-- 5. Ledger drift checks.
SELECT 'customer_balance_drift' AS alert_type, *
FROM v_customer_balance_drift
WHERE tenant_id = appsec.current_tenant_id()
UNION ALL
SELECT 'vendor_balance_drift' AS alert_type, *
FROM v_vendor_balance_drift
WHERE tenant_id = appsec.current_tenant_id();
