-- =============================================================================
-- CredaERP production go-live certification gate
--
-- Usage:
--   psql -v tenant_id=<tenant> -f src/main/resources/sql/go_live_certification.sql
--
-- This script is intentionally fail-closed. Any FAIL row raises an error at the
-- end so CI/CD, release engineers, and DBA runbooks cannot accidentally certify
-- an unsafe target database.
-- =============================================================================

\set ON_ERROR_STOP on
\pset pager off
\pset format aligned

\if :{?tenant_id}
\else
    \echo 'ERROR: tenant_id is required. Example: psql -v tenant_id=<tenant> -f src/main/resources/sql/go_live_certification.sql'
    \quit 64
\endif

\if :{?certification_profile}
\else
    \set certification_profile enterprise
\endif

SET statement_timeout = '5min';
SET lock_timeout = '10s';
SET idle_in_transaction_session_timeout = '60s';

SELECT set_config('app.tenant_id', :'tenant_id', false);
SELECT set_config('app.user_id', COALESCE(NULLIF(current_setting('app.user_id', true), ''), '0'), false);
SELECT set_config('app.certification_profile', lower(:'certification_profile'), false);

CREATE TEMP TABLE go_live_gate (
    gate_no     BIGSERIAL PRIMARY KEY,
    category    TEXT NOT NULL,
    gate_name   TEXT NOT NULL,
    status      TEXT NOT NULL CHECK (status IN ('PASS', 'WARN', 'FAIL')),
    detail      TEXT NOT NULL,
    checked_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) ON COMMIT PRESERVE ROWS;

CREATE OR REPLACE FUNCTION pg_temp.record_gate(
    p_category TEXT,
    p_gate_name TEXT,
    p_passed BOOLEAN,
    p_detail TEXT,
    p_warn_only BOOLEAN DEFAULT FALSE
) RETURNS VOID
LANGUAGE plpgsql
AS $$
BEGIN
    INSERT INTO go_live_gate (category, gate_name, status, detail)
    VALUES (
        p_category,
        p_gate_name,
        CASE
            WHEN p_passed THEN 'PASS'
            WHEN p_warn_only THEN 'WARN'
            ELSE 'FAIL'
        END,
        p_detail
    );
END;
$$;

-- -----------------------------------------------------------------------------
-- Release and platform gates
-- -----------------------------------------------------------------------------
SELECT pg_temp.record_gate(
    'release',
    'flyway_schema_history_present',
    to_regclass('public.flyway_schema_history') IS NOT NULL,
    CASE
        WHEN to_regclass('public.flyway_schema_history') IS NOT NULL THEN 'Flyway metadata table exists.'
        ELSE 'Flyway metadata table is missing.'
    END
);

SELECT pg_temp.record_gate(
    'release',
    'flyway_no_failed_migrations',
    NOT EXISTS (SELECT 1 FROM flyway_schema_history WHERE success = FALSE),
    'Failed Flyway migrations: ' || (SELECT COUNT(*) FROM flyway_schema_history WHERE success = FALSE)
);

SELECT pg_temp.record_gate(
    'release',
    'flyway_latest_version_at_least_v131',
    (SELECT COALESCE(MAX(version::INTEGER), 0) FROM flyway_schema_history WHERE success = TRUE AND version ~ '^[0-9]+$') >= 131,
    'Latest successful numeric Flyway version: ' ||
    (SELECT COALESCE(MAX(version::INTEGER), 0) FROM flyway_schema_history WHERE success = TRUE AND version ~ '^[0-9]+$')
);

SELECT pg_temp.record_gate(
    'procurement',
    'smart_procurement_schema_present',
    to_regclass('public.smart_procurement_draft') IS NOT NULL
        AND EXISTS (
            SELECT 1
            FROM information_schema.columns
            WHERE table_schema = 'public'
              AND table_name = 'smart_procurement_draft'
              AND column_name IN ('source_storage_path', 'source_document_hash', 'request_key')
            GROUP BY table_schema, table_name
            HAVING COUNT(*) = 3
        ),
    'Smart procurement drafts and evidence/idempotency columns must exist.'
);

SELECT pg_temp.record_gate(
    'procurement',
    'procurement_identity_guards_present',
    to_regclass('public.active_barcode_identity') IS NOT NULL
    AND (
        SELECT COUNT(*)
        FROM pg_trigger
        WHERE NOT tgisinternal
          AND tgname IN (
              'trg_guard_procurement_identity_duplicates',
              'trg_guard_active_variant_identity_duplicates',
              'trg_guard_active_item_barcode_identity',
              'trg_guard_active_variant_cross_item_barcode'
          )
    ) = 4,
    'Required procurement/barcode guard triggers: ' || (
        SELECT COUNT(*)
        FROM pg_trigger
        WHERE NOT tgisinternal
          AND tgname IN (
              'trg_guard_procurement_identity_duplicates',
              'trg_guard_active_variant_identity_duplicates',
              'trg_guard_active_item_barcode_identity',
              'trg_guard_active_variant_cross_item_barcode'
          )
    ) || '/4.'
);

SELECT pg_temp.record_gate(
    'procurement',
    'procurement_duplicate_identity_data_absent',
    NOT EXISTS (
        SELECT 1
        FROM (
            SELECT tenant_id, vendor_id, lower(btrim(vendor_invoice_no)) AS invoice_key
            FROM purchase_invoice
            WHERE tenant_id = (:'tenant_id')::INTEGER
              AND vendor_invoice_no IS NOT NULL
              AND btrim(vendor_invoice_no) <> ''
            GROUP BY tenant_id, vendor_id, lower(btrim(vendor_invoice_no))
            HAVING COUNT(*) > 1
        ) duplicate_invoices
    ) AND NOT EXISTS (
        SELECT 1
        FROM (
            SELECT tenant_id, lower(btrim(barcode)) AS barcode_key
            FROM item_variant
            WHERE tenant_id = (:'tenant_id')::INTEGER
              AND is_active
              AND barcode IS NOT NULL
              AND btrim(barcode) <> ''
            GROUP BY tenant_id, lower(btrim(barcode))
            HAVING COUNT(*) > 1
        ) duplicate_variants
    ) AND NOT EXISTS (
        SELECT 1
        FROM (
            SELECT tenant_id, lower(btrim(barcode)) AS barcode_key
            FROM item
            WHERE tenant_id = (:'tenant_id')::INTEGER
              AND is_active
              AND barcode IS NOT NULL
              AND btrim(barcode) <> ''
            UNION ALL
            SELECT tenant_id, lower(btrim(barcode)) AS barcode_key
            FROM item_variant
            WHERE tenant_id = (:'tenant_id')::INTEGER
              AND is_active
              AND barcode IS NOT NULL
              AND btrim(barcode) <> ''
        ) catalog_identities
        GROUP BY tenant_id, barcode_key
        HAVING COUNT(*) > 1
    ) AND NOT EXISTS (
        SELECT 1
        FROM (
            SELECT tenant_id, lower(btrim(sku)) AS sku_key
            FROM item_variant
            WHERE tenant_id = (:'tenant_id')::INTEGER
              AND is_active
              AND sku IS NOT NULL
              AND btrim(sku) <> ''
            GROUP BY tenant_id, lower(btrim(sku))
            HAVING COUNT(*) > 1
        ) duplicate_variant_skus
    ),
    'Duplicate vendor-invoice, variant barcode, variant SKU, or parent-item/variant barcode identity groups must be zero.'
);

SELECT pg_temp.record_gate(
    'procurement',
    'retail_assistant_line_tenant_fk_present',
    EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'fk_retail_assistant_line_tenant_bill'
          AND conrelid = 'retail_assistant_bill_line'::regclass
          AND contype = 'f'
          AND convalidated
    ),
    'Retail assistant lines must have a validated tenant-scoped foreign key to their bill.'
);

SELECT pg_temp.record_gate(
    'procurement',
    'variant_stock_reconciliation_present_and_clean',
    to_regclass('public.v_variant_stock_reconciliation') IS NOT NULL
        AND NOT EXISTS (
            SELECT 1
            FROM v_variant_stock_reconciliation
            WHERE tenant_id = (:'tenant_id')::INTEGER
              AND unallocated_stock < 0
        ),
    'Variant stock reconciliation view must exist with no negative unallocated stock.'
);

SELECT pg_temp.record_gate(
    'platform',
    'pgcrypto_extension_installed',
    EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'pgcrypto'),
    'pgcrypto is required for hash-chain and evidence hashing.'
);

SELECT pg_temp.record_gate(
    'platform',
    'pg_stat_statements_extension_installed',
    EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'pg_stat_statements'),
    'pg_stat_statements is required for enterprise query/latency surveillance.',
    current_setting('app.certification_profile', true) = 'retail_single_till'
);

SELECT pg_temp.record_gate(
    'platform',
    'pgaudit_extension_installed',
    EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'pgaudit'),
    'pgaudit must be installed and preloaded for enterprise SQL-level audit evidence.',
    current_setting('app.certification_profile', true) = 'retail_single_till'
);

SELECT pg_temp.record_gate(
    'platform',
    'wal_archiving_configured',
    lower(current_setting('archive_mode', true)) IN ('on', 'always')
        AND NULLIF(current_setting('archive_command', true), '') IS NOT NULL
        AND current_setting('archive_command', true) <> '(disabled)',
    'archive_mode=' || COALESCE(current_setting('archive_mode', true), '<unset>') ||
    ', archive_command=' || COALESCE(current_setting('archive_command', true), '<unset>') ||
    '. WAL archiving is enterprise/HA evidence; retail_single_till relies on verified daily backups.',
    current_setting('app.certification_profile', true) = 'retail_single_till'
);

SELECT pg_temp.record_gate(
    'platform',
    'wal_level_replica_or_logical',
    lower(current_setting('wal_level', true)) IN ('replica', 'logical'),
    'wal_level=' || COALESCE(current_setting('wal_level', true), '<unset>')
);

-- -----------------------------------------------------------------------------
-- Tenant isolation and least-privilege gates
-- -----------------------------------------------------------------------------
SELECT pg_temp.record_gate(
    'tenant_security',
    'tenant_session_bound',
    current_setting('app.tenant_id', true) = :'tenant_id',
    'app.tenant_id=' || COALESCE(current_setting('app.tenant_id', true), '<unset>')
);

SELECT pg_temp.record_gate(
    'tenant_security',
    'current_db_user_not_superuser_or_owner_bootstrap',
    EXISTS (
        SELECT 1
        FROM pg_roles
        WHERE rolname = current_user
          AND rolsuper = FALSE
          AND rolcreatedb = FALSE
          AND rolcreaterole = FALSE
    ),
    'current_user=' || current_user || '. Enterprise gates should run as the production app/read-audit role, not as postgres/superuser.',
    current_setting('app.certification_profile', true) = 'retail_single_till'
);

SELECT pg_temp.record_gate(
    'tenant_security',
    'least_privilege_roles_present',
    (
        SELECT COUNT(*)
        FROM pg_roles
        WHERE rolname IN (
            'arogyapos_owner',
            'arogyapos_app',
            'arogyapos_readonly',
            'arogyapos_audit',
            'arogyapos_rls_maintenance'
        )
    ) = 5,
    'CredaERP roles present: ' ||
    (
        SELECT COUNT(*)
        FROM pg_roles
        WHERE rolname IN (
            'arogyapos_owner',
            'arogyapos_app',
            'arogyapos_readonly',
            'arogyapos_audit',
            'arogyapos_rls_maintenance'
        )
    ) || '/5',
    current_setting('app.certification_profile', true) = 'retail_single_till'
);

WITH tenant_tables AS (
    SELECT c.oid, n.nspname, c.relname
    FROM pg_class c
    JOIN pg_namespace n ON n.oid = c.relnamespace
    JOIN pg_attribute a ON a.attrelid = c.oid
    WHERE n.nspname = 'public'
      AND c.relkind IN ('r', 'p')
      AND a.attname = 'tenant_id'
      AND a.attisdropped = FALSE
)
SELECT pg_temp.record_gate(
    'tenant_security',
    'tenant_id_defaults_removed',
    NOT EXISTS (
        SELECT 1
        FROM tenant_tables tt
        JOIN pg_attribute a ON a.attrelid = tt.oid AND a.attname = 'tenant_id'
        JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
    ),
    'Tenant columns with any DEFAULT: ' ||
    (
        SELECT COUNT(*)
        FROM tenant_tables tt
        JOIN pg_attribute a ON a.attrelid = tt.oid AND a.attname = 'tenant_id'
        JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
    )
);

WITH tenant_tables AS (
    SELECT c.oid, n.nspname, c.relname, a.attnotnull
    FROM pg_class c
    JOIN pg_namespace n ON n.oid = c.relnamespace
    JOIN pg_attribute a ON a.attrelid = c.oid
    WHERE n.nspname = 'public'
      AND c.relkind IN ('r', 'p')
      AND a.attname = 'tenant_id'
      AND a.attisdropped = FALSE
),
missing_required AS (
    SELECT tt.*
    FROM tenant_tables tt
    WHERE tt.attnotnull = FALSE
      AND NOT EXISTS (
          SELECT 1
          FROM pg_constraint con
          WHERE con.conrelid = tt.oid
            AND con.contype = 'c'
            AND con.convalidated = TRUE
            AND pg_get_constraintdef(con.oid) ILIKE '%tenant_id IS NOT NULL%'
      )
)
SELECT pg_temp.record_gate(
    'tenant_security',
    'tenant_id_not_null_enforced',
    NOT EXISTS (SELECT 1 FROM missing_required),
    'Tenant tables without NOT NULL or validated CHECK: ' || (SELECT COUNT(*) FROM missing_required)
);

WITH tenant_tables AS (
    SELECT c.oid, n.nspname, c.relname, c.relrowsecurity, c.relforcerowsecurity
    FROM pg_class c
    JOIN pg_namespace n ON n.oid = c.relnamespace
    JOIN pg_attribute a ON a.attrelid = c.oid
    WHERE n.nspname = 'public'
      AND c.relkind IN ('r', 'p')
      AND a.attname = 'tenant_id'
      AND a.attisdropped = FALSE
),
rls_gaps AS (
    SELECT *
    FROM tenant_tables
    WHERE relrowsecurity = FALSE OR relforcerowsecurity = FALSE
)
SELECT pg_temp.record_gate(
    'tenant_security',
    'rls_enabled_and_forced_on_tenant_tables',
    NOT EXISTS (SELECT 1 FROM rls_gaps),
    'Tenant tables without ENABLE/FORCE RLS: ' || (SELECT COUNT(*) FROM rls_gaps)
);

WITH tenant_tables AS (
    SELECT c.oid, n.nspname, c.relname
    FROM pg_class c
    JOIN pg_namespace n ON n.oid = c.relnamespace
    JOIN pg_attribute a ON a.attrelid = c.oid
    WHERE n.nspname = 'public'
      AND c.relkind IN ('r', 'p')
      AND a.attname = 'tenant_id'
      AND a.attisdropped = FALSE
),
trigger_gaps AS (
    SELECT *
    FROM tenant_tables tt
    WHERE NOT EXISTS (
        SELECT 1
        FROM pg_trigger tr
        WHERE tr.tgrelid = tt.oid
          AND tr.tgname = 'trg_enforce_tenant_binding'
          AND tr.tgisinternal = FALSE
    )
)
SELECT pg_temp.record_gate(
    'tenant_security',
    'tenant_binding_triggers_installed',
    NOT EXISTS (SELECT 1 FROM trigger_gaps),
    'Tenant tables missing trg_enforce_tenant_binding: ' || (SELECT COUNT(*) FROM trigger_gaps)
);

SELECT pg_temp.record_gate(
    'tenant_security',
    'tenant_security_functions_present',
    to_regprocedure('appsec.current_tenant_id()') IS NOT NULL
        AND to_regprocedure('appsec.rls_maintenance_allowed()') IS NOT NULL
        AND to_regprocedure('appsec.enforce_tenant_binding()') IS NOT NULL,
    'Required appsec functions: current_tenant_id, rls_maintenance_allowed, enforce_tenant_binding.'
);

-- -----------------------------------------------------------------------------
-- Accounting gates
-- -----------------------------------------------------------------------------
SELECT pg_temp.record_gate(
    'accounting',
    'gl_balance_constraint_trigger_present',
    EXISTS (
        SELECT 1
        FROM pg_trigger
        WHERE tgname = 'trg_assert_gl_voucher_balanced_line'
          AND tgrelid = 'gl_voucher_line'::regclass
          AND tgisinternal = FALSE
    ),
    'Deferred posted-voucher balance trigger exists on gl_voucher_line.'
);

SELECT pg_temp.record_gate(
    'accounting',
    'posted_gl_immutability_triggers_present',
    EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_block_posted_gl_voucher_mutation' AND tgrelid = 'gl_voucher'::regclass)
        AND EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_block_posted_gl_line_mutation' AND tgrelid = 'gl_voucher_line'::regclass),
    'Posted voucher and voucher-line immutability triggers must both exist.'
);

WITH unbalanced AS (
    SELECT v.id
    FROM gl_voucher v
    LEFT JOIN gl_voucher_line l ON l.voucher_id = v.id AND l.tenant_id = v.tenant_id
    WHERE v.tenant_id = (:'tenant_id')::INTEGER
      AND v.status = 'POSTED'
    GROUP BY v.id
    HAVING COUNT(l.id) = 0
        OR ABS(COALESCE(SUM(l.debit), 0) - COALESCE(SUM(l.credit), 0)) > 0.0001
)
SELECT pg_temp.record_gate(
    'accounting',
    'posted_gl_vouchers_balanced',
    NOT EXISTS (SELECT 1 FROM unbalanced),
    'Unbalanced or empty posted GL vouchers: ' || (SELECT COUNT(*) FROM unbalanced)
);

WITH orphan_sales AS (
    SELECT si.id
    FROM sales_invoice si
    WHERE si.tenant_id = (:'tenant_id')::INTEGER
      AND UPPER(COALESCE(si.status, 'ACTIVE')) NOT IN ('CANCELLED', 'CANCELED', 'VOID', 'DRAFT', 'HELD')
      AND NOT EXISTS (
          SELECT 1
          FROM gl_voucher gv
          WHERE gv.tenant_id = si.tenant_id
            AND gv.source_module IN ('SALE', 'SALES', 'SALES_INVOICE')
            AND gv.source_id = si.id
            AND gv.status = 'POSTED'
      )
)
SELECT pg_temp.record_gate(
    'accounting',
    'all_active_sales_have_posted_gl',
    NOT EXISTS (SELECT 1 FROM orphan_sales),
    'Active sales invoices without posted GL voucher: ' || (SELECT COUNT(*) FROM orphan_sales)
);

WITH orphan_purchases AS (
    SELECT pi.id
    FROM purchase_invoice pi
    WHERE pi.tenant_id = (:'tenant_id')::INTEGER
      AND NOT EXISTS (
          SELECT 1
          FROM gl_voucher gv
          WHERE gv.tenant_id = pi.tenant_id
            AND gv.source_module IN ('PURCHASE', 'PURCHASE_INVOICE')
            AND gv.source_id = pi.id
            AND gv.status = 'POSTED'
      )
)
SELECT pg_temp.record_gate(
    'accounting',
    'all_purchases_have_posted_gl',
    NOT EXISTS (SELECT 1 FROM orphan_purchases),
    'Purchase invoices without posted GL voucher: ' || (SELECT COUNT(*) FROM orphan_purchases)
);

SELECT pg_temp.record_gate(
    'accounting',
    'no_unresolved_gl_posting_failures',
    NOT EXISTS (
        SELECT 1
        FROM gl_posting_failure
        WHERE tenant_id = (:'tenant_id')::INTEGER
          AND resolved = FALSE
    ),
    'Unresolved GL posting failures: ' ||
    (
        SELECT COUNT(*)
        FROM gl_posting_failure
        WHERE tenant_id = (:'tenant_id')::INTEGER
          AND resolved = FALSE
    )
);

-- -----------------------------------------------------------------------------
-- Inventory/pharmacy gates
-- -----------------------------------------------------------------------------
WITH negative_stock AS (
    SELECT 'item' AS source_table, id FROM item WHERE tenant_id = (:'tenant_id')::INTEGER AND current_stock < 0
    UNION ALL
    SELECT 'item_batch', id FROM item_batch WHERE tenant_id = (:'tenant_id')::INTEGER AND quantity < 0
)
SELECT pg_temp.record_gate(
    'inventory_pharmacy',
    'stock_cannot_be_negative',
    NOT EXISTS (SELECT 1 FROM negative_stock),
    'Negative item/item_batch stock rows: ' || (SELECT COUNT(*) FROM negative_stock)
);

SELECT pg_temp.record_gate(
    'inventory_pharmacy',
    'expired_batch_sale_trigger_present',
    EXISTS (
        SELECT 1
        FROM pg_trigger
        WHERE tgname = 'trg_block_expired_sale_item'
          AND tgrelid = 'sales_item'::regclass
          AND tgisinternal = FALSE
    ),
    'DB-level expired-batch sale trigger exists on sales_item.'
);

WITH expired_sales AS (
    SELECT si.id
    FROM sales_item si
    JOIN sales_invoice inv ON inv.id = si.sales_id AND inv.tenant_id = si.tenant_id
    WHERE si.tenant_id = (:'tenant_id')::INTEGER
      AND si.expiry_date IS NOT NULL
      AND si.expiry_date < inv.invoice_date::DATE
      AND UPPER(COALESCE(inv.status, 'ACTIVE')) NOT IN ('CANCELLED', 'CANCELED', 'VOID', 'DRAFT', 'HELD')
)
SELECT pg_temp.record_gate(
    'inventory_pharmacy',
    'no_expired_batch_sales',
    NOT EXISTS (SELECT 1 FROM expired_sales),
    'Expired active sale item rows: ' || (SELECT COUNT(*) FROM expired_sales)
);

SELECT pg_temp.record_gate(
    'inventory_pharmacy',
    'prescription_evidence_store_present',
    to_regclass('public.prescription_attachment') IS NOT NULL
        AND EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_prescription_attachment_sha256')
        AND EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_block_prescription_attachment_mutation'),
    'Prescription attachment table, SHA-256 check, and append-only trigger must exist.'
);

SELECT pg_temp.record_gate(
    'inventory_pharmacy',
    'controlled_drug_refill_guard_present',
    to_regclass('public.controlled_drug_dispense_guard') IS NOT NULL
        AND EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_controlled_drug_guard_alert'),
    'Controlled drug refill guard and anomaly trigger must exist.'
);

SELECT pg_temp.record_gate(
    'inventory_pharmacy',
    'h1_x_prescription_triggers_present',
    EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_h1_require_prescription_attachment')
        AND EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_narcotics_require_prescription_attachment'),
    'H1 and Schedule X/Narcotics registers must require hashed prescription evidence.'
);

WITH h1_missing_evidence AS (
    SELECT h.id
    FROM h1_dispensing_register h
    WHERE h.tenant_id = (:'tenant_id')::INTEGER
      AND UPPER(COALESCE(h.event_type, 'SALE')) = 'SALE'
      AND UPPER(COALESCE(h.drug_schedule_name, '')) IN ('H1', 'X')
      AND NOT EXISTS (
          SELECT 1
          FROM prescription_attachment pa
          WHERE pa.tenant_id = h.tenant_id
            AND pa.schedule_code = UPPER(COALESCE(h.drug_schedule_name, ''))
            AND pa.rx_number = h.rx_number
            AND lower(btrim(pa.patient_name)) = lower(btrim(COALESCE(h.patient_name, h.customer_name, '')))
      )
)
SELECT pg_temp.record_gate(
    'inventory_pharmacy',
    'existing_h1_x_sales_have_prescription_evidence',
    NOT EXISTS (SELECT 1 FROM h1_missing_evidence),
    'Existing H1/X sale register rows missing matching prescription attachment: ' ||
    (SELECT COUNT(*) FROM h1_missing_evidence) ||
    '. Retail single-till deployments may retain physical prescription files, but digital hash evidence is preferred.',
    current_setting('app.certification_profile', true) = 'retail_single_till'
);

-- -----------------------------------------------------------------------------
-- GST and statutory evidence gates
-- -----------------------------------------------------------------------------
SELECT pg_temp.record_gate(
    'gst_statutory',
    'gst_snapshot_versioning_present',
    to_regclass('public.gst_return_snapshot_version') IS NOT NULL
        AND EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_hash_gst_snapshot_version')
        AND EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_block_gst_snapshot_mutation'),
    'Versioned GST snapshot table, hash trigger, and immutable trigger must exist.'
);

WITH gst_snapshot_hash_gaps AS (
    SELECT id
    FROM gst_return_snapshot_version
    WHERE tenant_id = (:'tenant_id')::INTEGER
      AND (
          json_sha256 IS NULL
          OR previous_hash IS NULL
          OR current_hash IS NULL
          OR json_sha256 !~ '^[0-9a-f]{64}$'
          OR current_hash !~ '^[0-9a-f]{64}$'
      )
)
SELECT pg_temp.record_gate(
    'gst_statutory',
    'gst_snapshot_hashes_complete',
    NOT EXISTS (SELECT 1 FROM gst_snapshot_hash_gaps),
    'GST snapshot versions with missing/invalid hashes: ' || (SELECT COUNT(*) FROM gst_snapshot_hash_gaps)
);

SELECT pg_temp.record_gate(
    'gst_statutory',
    'einvoice_outbox_idempotency_present',
    to_regclass('public.einvoice_outbox') IS NOT NULL
        AND (
            SELECT 1
            FROM (
                SELECT COUNT(*) AS constraint_count
                FROM pg_constraint
                WHERE conrelid = 'einvoice_outbox'::regclass
                  AND contype = 'u'
                  AND conname IN ('einvoice_outbox_tenant_id_sales_invoice_id_action_type_key',
                                  'einvoice_outbox_tenant_id_idempotency_key_key')
            ) c
            WHERE c.constraint_count = 2
        ) IS NOT NULL,
    'E-invoice outbox table and both unique idempotency constraints must exist for e-invoice-ready deployments.',
    current_setting('app.certification_profile', true) = 'retail_single_till'
);

-- -----------------------------------------------------------------------------
-- Forensic gates
-- -----------------------------------------------------------------------------
SELECT pg_temp.record_gate(
    'forensic',
    'audit_hash_chain_trigger_present',
    EXISTS (
        SELECT 1
        FROM pg_trigger
        WHERE tgname = 'trg_audit_log_hash'
          AND tgrelid = 'audit_log'::regclass
          AND tgisinternal = FALSE
    )
    AND to_regprocedure('fn_verify_audit_chain_enterprise(integer)') IS NOT NULL
    AND to_regprocedure('fn_audit_payload_v2(bigint,integer,timestamp without time zone,integer,text,text,text,text,integer,jsonb,jsonb,text,text)') IS NOT NULL,
    'Audit hash trigger and v2 verifier functions must exist.'
);

SELECT pg_temp.record_gate(
    'forensic',
    'audit_tables_append_only',
    EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_append_only_audit_log' AND tgrelid = 'audit_log'::regclass)
        AND EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_append_only_audit_log_archive' AND tgrelid = 'audit_log_archive'::regclass),
    'Active and archive audit tables must be append-only.'
);

WITH audit_issues AS (
    SELECT *
    FROM fn_verify_audit_chain_enterprise((:'tenant_id')::INTEGER)
)
SELECT pg_temp.record_gate(
    'forensic',
    'audit_chain_verifies',
    NOT EXISTS (SELECT 1 FROM audit_issues),
    'Audit chain verification issues: ' || (SELECT COUNT(*) FROM audit_issues)
);

WITH nightly AS (
    SELECT fn_run_nightly_forensic_integrity_checks((:'tenant_id')::INTEGER) AS finding_count
)
SELECT pg_temp.record_gate(
    'forensic',
    'nightly_forensic_integrity_zero_findings',
    (SELECT finding_count FROM nightly) = 0,
    'Nightly forensic finding count: ' || (SELECT finding_count FROM nightly)
);

SELECT pg_temp.record_gate(
    'forensic',
    'no_open_high_or_critical_tamper_alerts',
    NOT EXISTS (
        SELECT 1
        FROM forensic_tamper_alert
        WHERE tenant_id = (:'tenant_id')::INTEGER
          AND acknowledged = FALSE
          AND severity IN ('HIGH', 'CRITICAL')
    ),
    'Open HIGH/CRITICAL tamper alerts: ' ||
    (
        SELECT COUNT(*)
        FROM forensic_tamper_alert
        WHERE tenant_id = (:'tenant_id')::INTEGER
          AND acknowledged = FALSE
          AND severity IN ('HIGH', 'CRITICAL')
    )
);

-- -----------------------------------------------------------------------------
-- Reporting and operational survivability gates
-- -----------------------------------------------------------------------------
SELECT pg_temp.record_gate(
    'reporting_performance',
    'materialized_reporting_layer_present',
    to_regclass('public.mvw_dashboard_stats') IS NOT NULL
        AND to_regclass('public.mvw_fast_dashboard') IS NOT NULL
        AND to_regclass('public.mvw_monthly_sales_margin') IS NOT NULL
        AND to_regclass('public.mvw_hsn_tax_distribution') IS NOT NULL
        AND to_regclass('public.mvw_daily_gl_summary') IS NOT NULL
        AND to_regclass('public.mvw_inventory_valuation_snapshot') IS NOT NULL
        AND to_regclass('public.gl_account_balance_monthly') IS NOT NULL,
    'Dashboard/reporting materialized views and monthly GL balance table must exist.'
);

SELECT pg_temp.record_gate(
    'reporting_performance',
    'report_refresh_queue_healthy',
    NOT EXISTS (
        SELECT 1
        FROM report_refresh_queue
        WHERE tenant_id = (:'tenant_id')::INTEGER
          AND status = 'FAILED'
          AND requested_at >= CURRENT_TIMESTAMP - INTERVAL '7 days'
    ),
    'Failed report refresh jobs in last 7 days: ' ||
    (
        SELECT COUNT(*)
        FROM report_refresh_queue
        WHERE tenant_id = (:'tenant_id')::INTEGER
          AND status = 'FAILED'
          AND requested_at >= CURRENT_TIMESTAMP - INTERVAL '7 days'
    )
);

SELECT pg_temp.record_gate(
    'operations_dr',
    'recent_successful_backup_record',
    EXISTS (
        SELECT 1
        FROM backup_history
        WHERE status = 'SUCCESS'
          AND created_at >= CURRENT_TIMESTAMP - INTERVAL '24 hours'
          AND file_checksum IS NOT NULL
          AND length(file_checksum) >= 32
    ),
    'A successful backup_history row with checksum must exist within the last 24 hours.'
);

SELECT pg_temp.record_gate(
    'operations_dr',
    'recent_backup_verification_record',
    EXISTS (
        SELECT 1
        FROM backup_history
        WHERE status = 'SUCCESS'
          AND verified_at >= CURRENT_TIMESTAMP - INTERVAL '24 hours'
    ),
    'A backup_history row must have verified_at within the last 24 hours.'
);

-- -----------------------------------------------------------------------------
-- Final report and fail-closed exit
-- -----------------------------------------------------------------------------
TABLE go_live_gate ORDER BY category, gate_no;

WITH summary AS (
    SELECT
        COUNT(*) FILTER (WHERE status = 'PASS') AS pass_count,
        COUNT(*) FILTER (WHERE status = 'WARN') AS warn_count,
        COUNT(*) FILTER (WHERE status = 'FAIL') AS fail_count,
        CASE
            WHEN COUNT(*) FILTER (WHERE status = 'FAIL') = 0
                THEN GREATEST(90, 94 - COUNT(*) FILTER (WHERE status = 'WARN'))
            ELSE LEAST(89, GREATEST(0, 94 - (COUNT(*) FILTER (WHERE status = 'FAIL') * 8) - (COUNT(*) FILTER (WHERE status = 'WARN') * 2)))
        END AS certification_score
    FROM go_live_gate
)
SELECT
    pass_count,
    warn_count,
    fail_count,
    certification_score,
    CASE
        WHEN fail_count = 0 AND certification_score >= 90
             AND current_setting('app.certification_profile', true) = 'retail_single_till'
            THEN 'RETAIL_SINGLE_TILL_GO_LIVE_CERTIFIED'
        WHEN fail_count = 0 AND certification_score >= 90
            THEN 'ENTERPRISE_READY_GO_LIVE_CERTIFIED'
        ELSE 'GO_LIVE_BLOCKED'
    END AS final_status
FROM summary;

SELECT CASE
    WHEN COUNT(*) FILTER (WHERE status = 'FAIL') = 0 THEN 'true'
    ELSE 'false'
END AS go_live_ok
FROM go_live_gate
\gset

\if :go_live_ok
    \echo 'GO-LIVE CERTIFICATION PASSED'
\else
    \echo 'GO-LIVE CERTIFICATION FAILED: resolve FAIL rows above before production release.'
    DO $$
    BEGIN
        RAISE EXCEPTION 'GO_LIVE_CERTIFICATION_FAILED: resolve FAIL rows before production release';
    END
    $$;
\endif
