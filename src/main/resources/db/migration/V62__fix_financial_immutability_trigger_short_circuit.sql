-- =============================================================================
-- V60: Fix fn_enforce_financial_immutability trigger — PL/pgSQL short-circuit bug
-- =============================================================================
--
-- BUG:  When this trigger fires on tables like sales_item or purchase_item
--       during invoice cancellation, PostgreSQL evaluates the full expression:
--
--           IF TG_TABLE_NAME = 'gl_voucher_line' AND
--              (OLD.debit IS DISTINCT FROM NEW.debit OR ...)
--
--       PL/pgSQL does NOT reliably short-circuit AND when the right side accesses
--       OLD.* / NEW.* fields typed to the triggering table's row type.
--       Because sales_item has no `debit` column, PostgreSQL raises:
--           "record OLD has no field debit"
--
-- FIX:  Replace compound AND conditions with nested IF blocks, which guarantee
--       true short-circuit evaluation regardless of the triggering table's schema.
--
-- Symptom:  Invoice cancellation fails with JDBC_QUERY / TRANSACTION_FAILURE.
-- =============================================================================

CREATE OR REPLACE FUNCTION fn_enforce_financial_immutability()
RETURNS TRIGGER AS $$
DECLARE
    target_date DATE;
    t_id        INTEGER;
BEGIN
    -- -------------------------------------------------------------------------
    -- 1. Block all physical deletions on ledger tables
    -- -------------------------------------------------------------------------
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION
            'IMPERMISSIBLE OPERATION [ErrorCode: DELETE_BLOCKED]: '
            'Physical deletion of ledger records is forbidden on table %. '
            'Direct cancellations are prohibited; use reversal entries.',
            TG_TABLE_NAME;
    END IF;

    -- -------------------------------------------------------------------------
    -- 2. Period lock + critical column mutation guards (UPDATE only)
    -- -------------------------------------------------------------------------
    IF TG_OP = 'UPDATE' THEN

        -- Resolve the transaction date for the period-lock check
        IF TG_TABLE_NAME IN ('sales_invoice', 'purchase_invoice') THEN
            target_date := COALESCE(OLD.invoice_date::DATE, OLD.created_at::DATE);
        ELSIF TG_TABLE_NAME = 'gl_voucher' THEN
            target_date := OLD.voucher_date;
        ELSIF TG_TABLE_NAME = 'gl_voucher_line' THEN
            SELECT voucher_date INTO target_date
              FROM gl_voucher WHERE id = OLD.voucher_id;
        ELSIF TG_TABLE_NAME IN ('inventory_ledger', 'customer_ledger', 'vendor_ledger') THEN
            target_date := OLD.created_at::DATE;
        ELSE
            target_date := CURRENT_DATE;
        END IF;

        t_id := COALESCE(OLD.tenant_id, 1);

        -- Block modifications in closed financial periods
        IF fn_is_period_locked(t_id, target_date) THEN
            RAISE EXCEPTION
                'CLOSED_PERIOD_VIOLATION [ErrorCode: PERIOD_LOCKED]: '
                'Modification is forbidden. The transaction date (%) falls within '
                'a closed financial period.',
                target_date;
        END IF;

        -- Guard: invoice-level financial totals (sales_invoice / purchase_invoice)
        -- NOTE: Nested IF avoids accessing OLD.net_amount on unrelated tables.
        IF TG_TABLE_NAME IN ('sales_invoice', 'purchase_invoice') THEN
            IF OLD.net_amount      IS DISTINCT FROM NEW.net_amount      OR
               OLD.taxable_amount  IS DISTINCT FROM NEW.taxable_amount  OR
               OLD.tax_amount      IS DISTINCT FROM NEW.tax_amount
            THEN
                RAISE EXCEPTION
                    'CRITICAL_COLUMN_MUTATION_BLOCKED: Direct modification of invoice '
                    'amounts (net, tax, taxable) on table % is prohibited. '
                    'Adjustments must be posted as credit/debit notes.',
                    TG_TABLE_NAME;
            END IF;
        END IF;

        -- Guard: GL voucher line debits/credits/account
        -- NOTE: Nested IF prevents "record OLD has no field debit" on other tables.
        IF TG_TABLE_NAME = 'gl_voucher_line' THEN
            IF OLD.debit      IS DISTINCT FROM NEW.debit      OR
               OLD.credit     IS DISTINCT FROM NEW.credit     OR
               OLD.account_id IS DISTINCT FROM NEW.account_id
            THEN
                RAISE EXCEPTION
                    'CRITICAL_COLUMN_MUTATION_BLOCKED: Direct modification of GL ledger '
                    'entries is prohibited. Reversals must be posted as correction '
                    'journal vouchers.';
            END IF;
        END IF;

        -- Guard: sub-ledger amounts (inventory / customer / vendor)
        -- NOTE: Nested IF prevents accessing debit_amount on unrelated tables.
        IF TG_TABLE_NAME IN ('inventory_ledger', 'customer_ledger', 'vendor_ledger') THEN
            IF OLD.quantity      IS DISTINCT FROM NEW.quantity      OR
               OLD.debit_amount  IS DISTINCT FROM NEW.debit_amount  OR
               OLD.credit_amount IS DISTINCT FROM NEW.credit_amount
            THEN
                RAISE EXCEPTION
                    'CRITICAL_COLUMN_MUTATION_BLOCKED: Direct modification of '
                    'sub-ledger amounts is prohibited.';
            END IF;
        END IF;

    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
