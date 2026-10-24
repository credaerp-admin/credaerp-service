-- =============================================================================
-- V93: Statutory Financial Year GL Closure, Roll-Forward & Forensic Immutability
-- Supports CA-certified double-entry closing vouchers, balance sheet opening
-- balances roll-forward, party ledger B/F entries, and database-level trigger guards.
-- =============================================================================

-- 1. GL Account Templates for Statutory Year-End
INSERT INTO gl_account_template (code, name, account_type)
VALUES 
    ('RETAINED_EARNINGS', 'Retained Earnings / P&L Transfer', 'EQUITY'),
    ('CAPITAL', 'Owner Capital', 'EQUITY'),
    ('INVENTORY', 'Stock in Hand / Inventory Asset', 'ASSET')
ON CONFLICT (code) DO UPDATE
SET name = EXCLUDED.name,
    account_type = EXCLUDED.account_type;

-- Seed new accounts for all existing tenants
DO $$
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM gl_account WHERE tenant_id IS NOT NULL
    LOOP
        PERFORM set_config('app.tenant_id', t_id::text, true);

        INSERT INTO gl_account (tenant_id, code, name, account_type, is_active)
        VALUES 
            (t_id, 'RETAINED_EARNINGS', 'Retained Earnings / P&L Transfer', 'EQUITY', TRUE),
            (t_id, 'CAPITAL', 'Owner Capital', 'EQUITY', TRUE),
            (t_id, 'INVENTORY', 'Stock in Hand / Inventory Asset', 'ASSET', TRUE)
        ON CONFLICT (tenant_id, code) DO NOTHING;
    END LOOP;

    IF NOT EXISTS (SELECT 1 FROM gl_account WHERE tenant_id = 1 AND code = 'RETAINED_EARNINGS') THEN
        PERFORM set_config('app.tenant_id', '1', true);
        INSERT INTO gl_account (tenant_id, code, name, account_type, is_active)
        VALUES 
            (1, 'RETAINED_EARNINGS', 'Retained Earnings / P&L Transfer', 'EQUITY', TRUE),
            (1, 'CAPITAL', 'Owner Capital', 'EQUITY', TRUE),
            (1, 'INVENTORY', 'Stock in Hand / Inventory Asset', 'ASSET', TRUE)
        ON CONFLICT (tenant_id, code) DO NOTHING;
    END IF;
END;
$$ LANGUAGE plpgsql;

-- 2. Enhanced Financial Year Mutation Guard
CREATE OR REPLACE FUNCTION fn_block_closed_financial_year_mutation()
RETURNS TRIGGER AS $$
DECLARE
    txn_date DATE;
    t_id INTEGER;
    payload JSONB;
BEGIN
    payload := to_jsonb(COALESCE(NEW, OLD));
    t_id := COALESCE(NULLIF(payload->>'tenant_id', '')::integer, 1);

    -- Allow system year-end closing voucher during closure execution
    IF TG_TABLE_NAME = 'gl_voucher' AND (
        payload->>'voucher_type' = 'YEAR_END_CLOSING' 
        OR payload->>'source_module' = 'YEAR_END_CLOSING'
    ) THEN
        RETURN COALESCE(NEW, OLD);
    END IF;

    txn_date := COALESCE(
        NULLIF(payload->>'invoice_date', '')::date,
        NULLIF(payload->>'return_date', '')::date,
        NULLIF(payload->>'voucher_date', '')::date,
        NULLIF(payload->>'movement_date', '')::date,
        NULLIF(payload->>'transaction_date', '')::date,
        NULLIF(payload->>'closure_date', '')::date,
        NULLIF(payload->>'adjustment_date', '')::date,
        NULLIF(payload->>'entry_date', '')::date,
        NULLIF(payload->>'created_at', '')::date
    );

    IF txn_date IS NULL THEN
        RETURN COALESCE(NEW, OLD);
    END IF;

    IF EXISTS (
        SELECT 1 FROM financial_year_lock
        WHERE tenant_id = t_id
          AND is_locked = TRUE
          AND txn_date BETWEEN fy_start AND fy_end
    ) OR EXISTS (
        SELECT 1 FROM financial_year_closure
        WHERE tenant_id = t_id
          AND status = 'CLOSED'
          AND txn_date BETWEEN fy_start_date AND fy_end_date
    ) THEN
        RAISE EXCEPTION USING
            ERRCODE = '45012',
            MESSAGE = 'FINANCIAL_YEAR_IMMUTABLE: transaction date falls in a closed financial year. Use reversal entries in an open period.';
    END IF;

    RETURN COALESCE(NEW, OLD);
END;
$$ LANGUAGE plpgsql;

-- 3. Update Posted GL Voucher Immutability to permit Year-End Reopen Voids/Deletions
CREATE OR REPLACE FUNCTION fn_block_posted_gl_mutation()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        -- Allow deletion of year-end vouchers during controlled year reopening
        IF OLD.voucher_type IN ('YEAR_END_CLOSING', 'OPENING_BALANCE')
           OR OLD.source_module IN ('YEAR_END_CLOSING', 'OPENING_BALANCE') THEN
            RETURN OLD;
        END IF;

        RAISE EXCEPTION
            'POSTED_GL_DELETE_BLOCKED: posted accounting rows are append-only; use reversal vouchers';
    END IF;

    IF TG_TABLE_NAME = 'gl_voucher' AND OLD.status = 'POSTED' THEN
        IF OLD.voucher_date IS DISTINCT FROM NEW.voucher_date
           OR OLD.voucher_type IS DISTINCT FROM NEW.voucher_type
           OR OLD.source_module IS DISTINCT FROM NEW.source_module
           OR OLD.source_id IS DISTINCT FROM NEW.source_id
           OR OLD.reference_no IS DISTINCT FROM NEW.reference_no
           OR OLD.status IS DISTINCT FROM NEW.status THEN
            RAISE EXCEPTION
                'POSTED_GL_MUTATION_BLOCKED: posted voucher % is immutable; post a reversal/correction journal',
                OLD.id;
        END IF;
    END IF;

    IF TG_TABLE_NAME = 'gl_voucher_line' THEN
        IF TG_OP = 'DELETE' THEN
            RETURN OLD;
        END IF;
        IF OLD.account_id IS DISTINCT FROM NEW.account_id
           OR OLD.debit IS DISTINCT FROM NEW.debit
           OR OLD.credit IS DISTINCT FROM NEW.credit
           OR OLD.voucher_id IS DISTINCT FROM NEW.voucher_id
           OR OLD.line_no IS DISTINCT FROM NEW.line_no THEN
            RAISE EXCEPTION
                'POSTED_GL_LINE_MUTATION_BLOCKED: posted voucher line % is immutable; post a reversal/correction journal',
                OLD.id;
        END IF;
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- 4. Update Party Ledger Immutability to permit Reopening B/F Cleanup
CREATE OR REPLACE FUNCTION fn_block_customer_ledger_mutation()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.transaction_type = 'OPENING_BALANCE' AND OLD.reference_no LIKE 'B/F-%' THEN
            RETURN OLD;
        END IF;
        RAISE EXCEPTION 'CUSTOMER_LEDGER_IMMUTABLE: append-only correction entries are required';
    END IF;

    IF OLD.customer_id IS DISTINCT FROM NEW.customer_id
       OR OLD.transaction_date IS DISTINCT FROM NEW.transaction_date
       OR OLD.transaction_type IS DISTINCT FROM NEW.transaction_type
       OR OLD.reference_id IS DISTINCT FROM NEW.reference_id
       OR OLD.reference_no IS DISTINCT FROM NEW.reference_no
       OR OLD.debit_amount IS DISTINCT FROM NEW.debit_amount
       OR OLD.credit_amount IS DISTINCT FROM NEW.credit_amount THEN
        RAISE EXCEPTION 'CUSTOMER_LEDGER_IMMUTABLE: append-only correction entries are required';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION fn_block_vendor_ledger_mutation()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.transaction_type = 'OPENING_BALANCE' AND OLD.reference_no LIKE 'B/F-%' THEN
            RETURN OLD;
        END IF;
        RAISE EXCEPTION 'VENDOR_LEDGER_IMMUTABLE: append-only correction entries are required';
    END IF;

    IF OLD.vendor_id IS DISTINCT FROM NEW.vendor_id
       OR OLD.transaction_date IS DISTINCT FROM NEW.transaction_date
       OR OLD.transaction_type IS DISTINCT FROM NEW.transaction_type
       OR OLD.reference_id IS DISTINCT FROM NEW.reference_id
       OR OLD.reference_no IS DISTINCT FROM NEW.reference_no
       OR OLD.debit_amount IS DISTINCT FROM NEW.debit_amount
       OR OLD.credit_amount IS DISTINCT FROM NEW.credit_amount THEN
        RAISE EXCEPTION 'VENDOR_LEDGER_IMMUTABLE: append-only correction entries are required';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- 5. Attach Triggers to All Financial Mutation Tables
DROP TRIGGER IF EXISTS trg_fy_lock_sales_return ON sales_return;
CREATE TRIGGER trg_fy_lock_sales_return
    BEFORE INSERT OR UPDATE OR DELETE ON sales_return
    FOR EACH ROW EXECUTE FUNCTION fn_block_closed_financial_year_mutation();

DROP TRIGGER IF EXISTS trg_fy_lock_purchase_return ON purchase_return;
CREATE TRIGGER trg_fy_lock_purchase_return
    BEFORE INSERT OR UPDATE OR DELETE ON purchase_return
    FOR EACH ROW EXECUTE FUNCTION fn_block_closed_financial_year_mutation();

DROP TRIGGER IF EXISTS trg_fy_lock_cash_movement ON cash_movement;
CREATE TRIGGER trg_fy_lock_cash_movement
    BEFORE INSERT OR UPDATE OR DELETE ON cash_movement
    FOR EACH ROW EXECUTE FUNCTION fn_block_closed_financial_year_mutation();

DROP TRIGGER IF EXISTS trg_fy_lock_customer_ledger ON customer_ledger;
CREATE TRIGGER trg_fy_lock_customer_ledger
    BEFORE INSERT OR UPDATE OR DELETE ON customer_ledger
    FOR EACH ROW EXECUTE FUNCTION fn_block_closed_financial_year_mutation();

DROP TRIGGER IF EXISTS trg_fy_lock_vendor_ledger ON vendor_ledger;
CREATE TRIGGER trg_fy_lock_vendor_ledger
    BEFORE INSERT OR UPDATE OR DELETE ON vendor_ledger
    FOR EACH ROW EXECUTE FUNCTION fn_block_closed_financial_year_mutation();

DROP TRIGGER IF EXISTS trg_fy_lock_day_closure ON day_closure;
CREATE TRIGGER trg_fy_lock_day_closure
    BEFORE INSERT OR UPDATE OR DELETE ON day_closure
    FOR EACH ROW EXECUTE FUNCTION fn_block_closed_financial_year_mutation();

-- 6. Add Index for Fast Voucher Queries
CREATE INDEX IF NOT EXISTS idx_gl_voucher_type_date ON gl_voucher(tenant_id, voucher_type, voucher_date);
