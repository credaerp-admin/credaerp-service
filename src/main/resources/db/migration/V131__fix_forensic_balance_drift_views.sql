CREATE OR REPLACE VIEW v_customer_current_balances AS
SELECT
    c.tenant_id,
    c.id AS customer_id,
    c.name,
    GREATEST(COALESCE(SUM(cl.debit_amount - cl.credit_amount), 0), 0) AS calculated_balance
FROM customer c
LEFT JOIN customer_ledger cl
    ON cl.customer_id = c.id
   AND cl.tenant_id = c.tenant_id
GROUP BY c.tenant_id, c.id, c.name;

CREATE OR REPLACE VIEW v_customer_balance_drift AS
SELECT
    c.id AS customer_id,
    c.name,
    c.current_balance AS cached_balance,
    v.calculated_balance,
    (c.current_balance - v.calculated_balance) AS balance_drift,
    c.tenant_id
FROM customer c
JOIN v_customer_current_balances v
  ON v.tenant_id = c.tenant_id
 AND v.customer_id = c.id
WHERE ABS(c.current_balance - v.calculated_balance) > 0.001;

CREATE OR REPLACE VIEW v_vendor_current_balances AS
SELECT
    v.tenant_id,
    v.id AS vendor_id,
    v.name,
    GREATEST(COALESCE(SUM(vl.credit_amount - vl.debit_amount), 0), 0) AS calculated_balance
FROM vendor v
LEFT JOIN vendor_ledger vl
    ON vl.vendor_id = v.id
   AND vl.tenant_id = v.tenant_id
GROUP BY v.tenant_id, v.id, v.name;

CREATE OR REPLACE VIEW v_vendor_balance_drift AS
SELECT
    v.id AS vendor_id,
    v.name,
    v.outstanding_balance AS cached_balance,
    vcb.calculated_balance,
    (v.outstanding_balance - vcb.calculated_balance) AS balance_drift,
    v.tenant_id
FROM vendor v
JOIN v_vendor_current_balances vcb
  ON vcb.tenant_id = v.tenant_id
 AND vcb.vendor_id = v.id
WHERE ABS(v.outstanding_balance - vcb.calculated_balance) > 0.001;

CREATE OR REPLACE FUNCTION fn_run_nightly_forensic_integrity_checks(p_tenant_id INTEGER)
RETURNS INTEGER AS $$
DECLARE
    findings INTEGER;
    total_findings INTEGER := 0;
BEGIN
    SELECT COUNT(*) INTO findings FROM fn_verify_audit_chain_enterprise(p_tenant_id);
    total_findings := total_findings + findings;
    INSERT INTO forensic_integrity_check (check_name, severity, result, finding_count, detail, tenant_id)
    VALUES ('audit_hash_chain', CASE WHEN findings > 0 THEN 'CRITICAL' ELSE 'INFO' END,
            CASE WHEN findings > 0 THEN 'FAILED' ELSE 'PASSED' END,
            findings, 'Active/archive audit hash-chain continuity', p_tenant_id);

    SELECT COUNT(*) INTO findings
    FROM v_customer_balance_drift
    WHERE tenant_id = p_tenant_id;
    total_findings := total_findings + findings;
    INSERT INTO forensic_integrity_check (check_name, severity, result, finding_count, detail, tenant_id)
    VALUES ('customer_balance_drift', CASE WHEN findings > 0 THEN 'WARN' ELSE 'INFO' END,
            CASE WHEN findings > 0 THEN 'FAILED' ELSE 'PASSED' END,
            findings, 'Cached customer balances versus ledger sum', p_tenant_id);

    SELECT COUNT(*) INTO findings
    FROM v_vendor_balance_drift
    WHERE tenant_id = p_tenant_id;
    total_findings := total_findings + findings;
    INSERT INTO forensic_integrity_check (check_name, severity, result, finding_count, detail, tenant_id)
    VALUES ('vendor_balance_drift', CASE WHEN findings > 0 THEN 'WARN' ELSE 'INFO' END,
            CASE WHEN findings > 0 THEN 'FAILED' ELSE 'PASSED' END,
            findings, 'Cached vendor balances versus ledger sum', p_tenant_id);

    UPDATE forensic_tamper_alert a
    SET acknowledged = TRUE,
        acknowledged_at = CURRENT_TIMESTAMP,
        acknowledged_by = NULL
    WHERE a.tenant_id = p_tenant_id
      AND a.acknowledged = FALSE
      AND a.alert_type = 'CUSTOMER_LEDGER_DRIFT'
      AND NOT EXISTS (
          SELECT 1
          FROM v_customer_balance_drift d
          WHERE d.tenant_id = a.tenant_id
            AND d.customer_id = a.entity_id
      );

    UPDATE forensic_tamper_alert a
    SET acknowledged = TRUE,
        acknowledged_at = CURRENT_TIMESTAMP,
        acknowledged_by = NULL
    WHERE a.tenant_id = p_tenant_id
      AND a.acknowledged = FALSE
      AND a.alert_type = 'VENDOR_LEDGER_DRIFT'
      AND NOT EXISTS (
          SELECT 1
          FROM v_vendor_balance_drift d
          WHERE d.tenant_id = a.tenant_id
            AND d.vendor_id = a.entity_id
      );

    PERFORM fn_anchor_audit_chain(p_tenant_id);
    PERFORM fn_raise_forensic_tamper_alerts(p_tenant_id);
    RETURN total_findings;
END;
$$ LANGUAGE plpgsql;
