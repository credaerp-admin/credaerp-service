-- Phase 7 forensic tamper-alert SQL.
-- Requires app.tenant_id to be set on the session.

-- Run nightly after close of business.
SELECT fn_run_nightly_forensic_integrity_checks(appsec.current_tenant_id()) AS forensic_findings;

-- Open alerts requiring review.
SELECT
    id,
    detected_at,
    tenant_id,
    severity,
    alert_type,
    entity_table,
    entity_id,
    detail,
    payload_json
FROM forensic_tamper_alert
WHERE tenant_id = appsec.current_tenant_id()
  AND acknowledged = FALSE
ORDER BY
    CASE severity WHEN 'CRITICAL' THEN 1 WHEN 'HIGH' THEN 2 WHEN 'WARN' THEN 3 ELSE 4 END,
    detected_at DESC;

-- Hash-chain continuity.
SELECT *
FROM fn_verify_audit_chain_enterprise(appsec.current_tenant_id());

-- Chain anchor history.
SELECT *
FROM forensic_chain_anchor
WHERE tenant_id = appsec.current_tenant_id()
ORDER BY computed_at DESC;

-- Recent failed forensic checks.
SELECT *
FROM forensic_integrity_check
WHERE tenant_id = appsec.current_tenant_id()
  AND checked_at >= now() - INTERVAL '7 days'
  AND result <> 'PASSED'
ORDER BY checked_at DESC;
