-- =============================================================================
-- V46: Database Immutability and Closed Period Enforcement
-- Imposes database-level protections on core financial tables, making critical
-- audit logs, statutory registers, and closed periods immutable.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. closed_financial_periods Table
--    Maintains the authoritative metadata for locked days, months, and years.
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS closed_financial_periods (
    id                  BIGSERIAL PRIMARY KEY,
    tenant_id           INTEGER NOT NULL DEFAULT 1,
    period_start        DATE NOT NULL,
    period_end          DATE NOT NULL,
    is_closed           BOOLEAN DEFAULT TRUE,
    closed_at           TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    closed_by           VARCHAR(100),
    period_type         VARCHAR(20) CHECK (period_type IN ('DAY', 'GST_MONTH', 'FINANCIAL_YEAR')),
    CONSTRAINT uq_period_tenant_type UNIQUE (tenant_id, period_type, period_start, period_end)
);

CREATE INDEX IF NOT EXISTS idx_closed_periods_lookup
    ON closed_financial_periods (tenant_id, period_start, period_end)
    WHERE is_closed = TRUE;

COMMENT ON TABLE closed_financial_periods IS
    'Authoritative ledger lock registry. Defines day, month, and year blocks where updates are strictly forbidden.';

-- -----------------------------------------------------------------------------
-- 2. fn_is_period_locked Function
--    Procedurally checks if a transaction date falls inside ANY locked period.
--    This function is invoked by BEFORE triggers on all core ledger tables.
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_is_period_locked(t_id INTEGER, txn_date DATE)
RETURNS BOOLEAN AS $$
BEGIN
    RETURN EXISTS (
        SELECT 1 FROM closed_financial_periods
        WHERE tenant_id = t_id
          AND txn_date >= period_start
          AND txn_date <= period_end
          AND is_closed = TRUE
    );
END;
$$ LANGUAGE plpgsql STABLE;

-- -----------------------------------------------------------------------------
-- 3. fn_enforce_financial_immutability Function
--    Enforces core immutability constraints. Blocks all physical deletions.
--    Prevents any updates to critical financial columns and closed periods.
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_enforce_financial_immutability()
RETURNS TRIGGER AS $$
DECLARE
    target_date DATE;
    t_id INTEGER;
BEGIN
    -- 1. Block all physical deletions on ledger tables
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'IMPERMISSIBLE OPERATION [ErrorCode: DELETE_BLOCKED]: Physical deletion of ledger records is forbidden on table %. Direct cancellations are prohibited; use reversal entries.', TG_TABLE_NAME;
    END IF;

    -- 2. Enforce locked period checks and prevent critical mutations on UPDATE
    IF TG_OP = 'UPDATE' THEN
        -- Resolve transaction date based on row columns
        IF TG_TABLE_NAME IN ('sales_invoice', 'purchase_invoice') THEN
            target_date := COALESCE(OLD.invoice_date::DATE, OLD.created_at::DATE);
        ELSIF TG_TABLE_NAME = 'gl_voucher' THEN
            target_date := OLD.voucher_date;
        ELSIF TG_TABLE_NAME = 'gl_voucher_line' THEN
            SELECT voucher_date INTO target_date FROM gl_voucher WHERE id = OLD.voucher_id;
        ELSIF TG_TABLE_NAME IN ('inventory_ledger', 'customer_ledger', 'vendor_ledger') THEN
            target_date := OLD.created_at::DATE;
        ELSE
            target_date := CURRENT_DATE;
        END IF;

        t_id := COALESCE(OLD.tenant_id, 1);

        -- Check closed periods
        IF fn_is_period_locked(t_id, target_date) THEN
            RAISE EXCEPTION 'CLOSED_PERIOD_VIOLATION [ErrorCode: PERIOD_LOCKED]: Modification is forbidden. The transaction date (%) falls within a closed financial period.', target_date;
        END IF;

        -- Block direct mutations of critical financial value columns
        IF TG_TABLE_NAME IN ('sales_invoice', 'purchase_invoice') AND 
           (OLD.net_amount IS DISTINCT FROM NEW.net_amount OR 
            OLD.taxable_amount IS DISTINCT FROM NEW.taxable_amount OR 
            OLD.tax_amount IS DISTINCT FROM NEW.tax_amount) THEN
                RAISE EXCEPTION 'CRITICAL_COLUMN_MUTATION_BLOCKED: Direct modification of invoice amounts (net, tax, taxable) on table % is prohibited. Adjustments must be posted as credit/debit notes.', TG_TABLE_NAME;
        END IF;

        IF TG_TABLE_NAME = 'gl_voucher_line' AND 
           (OLD.debit IS DISTINCT FROM NEW.debit OR 
            OLD.credit IS DISTINCT FROM NEW.credit OR 
            OLD.account_id IS DISTINCT FROM NEW.account_id) THEN
                RAISE EXCEPTION 'CRITICAL_COLUMN_MUTATION_BLOCKED: Direct modification of GL ledger entries is prohibited. Reversals must be posted as correction journal vouchers.';
        END IF;

        IF TG_TABLE_NAME IN ('inventory_ledger', 'customer_ledger', 'vendor_ledger') AND 
           (OLD.quantity IS DISTINCT FROM NEW.quantity OR 
            OLD.debit_amount IS DISTINCT FROM NEW.debit_amount OR 
            OLD.credit_amount IS DISTINCT FROM NEW.credit_amount) THEN
                RAISE EXCEPTION 'CRITICAL_COLUMN_MUTATION_BLOCKED: Direct modification of sub-ledger amounts is prohibited.';
        END IF;
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- -----------------------------------------------------------------------------
-- 4. fn_prevent_all_mutation Function
--    Strictly blocks all updates and deletions on append-only compliance logs.
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_prevent_all_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'TAMPER_DETECTION_VIOLATION [ErrorCode: APPEND_ONLY]: Table % is strictly append-only. All updates and deletions are forbidden.', TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;

-- -----------------------------------------------------------------------------
-- 5. Trigger Definitions
-- -----------------------------------------------------------------------------

-- Triggers for Operational/Ledger Tables (Enforced Immutability)
CREATE TRIGGER trg_immutability_sales_invoice
    BEFORE UPDATE OR DELETE ON sales_invoice
    FOR EACH ROW EXECUTE FUNCTION fn_enforce_financial_immutability();

CREATE TRIGGER trg_immutability_sales_item
    BEFORE UPDATE OR DELETE ON sales_item
    FOR EACH ROW EXECUTE FUNCTION fn_enforce_financial_immutability();

CREATE TRIGGER trg_immutability_purchase_invoice
    BEFORE UPDATE OR DELETE ON purchase_invoice
    FOR EACH ROW EXECUTE FUNCTION fn_enforce_financial_immutability();

CREATE TRIGGER trg_immutability_purchase_item
    BEFORE UPDATE OR DELETE ON purchase_item
    FOR EACH ROW EXECUTE FUNCTION fn_enforce_financial_immutability();

CREATE TRIGGER trg_immutability_gl_voucher
    BEFORE UPDATE OR DELETE ON gl_voucher
    FOR EACH ROW EXECUTE FUNCTION fn_enforce_financial_immutability();

CREATE TRIGGER trg_immutability_gl_voucher_line
    BEFORE UPDATE OR DELETE ON gl_voucher_line
    FOR EACH ROW EXECUTE FUNCTION fn_enforce_financial_immutability();

CREATE TRIGGER trg_immutability_customer_ledger
    BEFORE UPDATE OR DELETE ON customer_ledger
    FOR EACH ROW EXECUTE FUNCTION fn_enforce_financial_immutability();

CREATE TRIGGER trg_immutability_vendor_ledger
    BEFORE UPDATE OR DELETE ON vendor_ledger
    FOR EACH ROW EXECUTE FUNCTION fn_enforce_financial_immutability();

CREATE TRIGGER trg_immutability_inventory_ledger
    BEFORE UPDATE OR DELETE ON inventory_ledger
    FOR EACH ROW EXECUTE FUNCTION fn_enforce_financial_immutability();

-- Triggers for Append-Only Logs and Compliance Registers
DROP TRIGGER IF EXISTS trg_append_only_audit_log ON audit_log;
CREATE TRIGGER trg_append_only_audit_log
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION fn_prevent_all_mutation();

CREATE TRIGGER trg_append_only_audit_log_archive
    BEFORE UPDATE OR DELETE ON audit_log_archive
    FOR EACH ROW EXECUTE FUNCTION fn_prevent_all_mutation();

CREATE TRIGGER trg_append_only_inventory_ledger_archive
    BEFORE UPDATE OR DELETE ON inventory_ledger_archive
    FOR EACH ROW EXECUTE FUNCTION fn_prevent_all_mutation();

DROP RULE IF EXISTS no_delete_narcotics_register ON narcotics_register;
CREATE TRIGGER trg_append_only_narcotics_register
    BEFORE UPDATE OR DELETE ON narcotics_register
    FOR EACH ROW EXECUTE FUNCTION fn_prevent_all_mutation();

DROP RULE IF EXISTS no_delete_h1_register ON h1_dispensing_register;
CREATE TRIGGER trg_append_only_h1_register
    BEFORE UPDATE OR DELETE ON h1_dispensing_register
    FOR EACH ROW EXECUTE FUNCTION fn_prevent_all_mutation();
