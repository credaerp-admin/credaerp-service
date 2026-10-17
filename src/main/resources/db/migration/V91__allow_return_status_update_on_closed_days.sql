-- V91: Allow invoice status and settlement updates on closed days
-- Allows sales returns and payment settlements on past invoices without violating period lock,
-- while continuing to strictly protect immutable financial amounts, tax, and invoice dates.

CREATE OR REPLACE FUNCTION fn_verify_period_lock()
RETURNS TRIGGER AS $$
DECLARE
    txn_date DATE;
    t_id INTEGER;
    v_is_locked BOOLEAN;
BEGIN
    IF TG_OP = 'UPDATE' THEN
        -- Allow lifecycle status and payment/balance tracking updates (e.g., sales returns, customer receipts)
        -- without being blocked by past day closures, as long as core financial and tax amounts are unchanged.
        IF TG_TABLE_NAME = 'sales_invoice' THEN
            IF (OLD.invoice_no IS NOT DISTINCT FROM NEW.invoice_no)
               AND (OLD.invoice_date IS NOT DISTINCT FROM NEW.invoice_date)
               AND (OLD.net_amount IS NOT DISTINCT FROM NEW.net_amount)
               AND (OLD.tax_amount IS NOT DISTINCT FROM NEW.tax_amount)
               AND (OLD.total_amount IS NOT DISTINCT FROM NEW.total_amount)
               AND (OLD.cgst_amount IS NOT DISTINCT FROM NEW.cgst_amount)
               AND (OLD.sgst_amount IS NOT DISTINCT FROM NEW.sgst_amount)
               AND (OLD.igst_amount IS NOT DISTINCT FROM NEW.igst_amount) THEN
                RETURN NEW;
            END IF;
        END IF;

        IF TG_TABLE_NAME = 'purchase_invoice' THEN
            IF (OLD.invoice_no IS NOT DISTINCT FROM NEW.invoice_no)
               AND (OLD.invoice_date IS NOT DISTINCT FROM NEW.invoice_date)
               AND (OLD.net_amount IS NOT DISTINCT FROM NEW.net_amount)
               AND (OLD.tax_amount IS NOT DISTINCT FROM NEW.tax_amount)
               AND (OLD.total_amount IS NOT DISTINCT FROM NEW.total_amount)
               AND (OLD.cgst_amount IS NOT DISTINCT FROM NEW.cgst_amount)
               AND (OLD.sgst_amount IS NOT DISTINCT FROM NEW.sgst_amount)
               AND (OLD.igst_amount IS NOT DISTINCT FROM NEW.igst_amount) THEN
                RETURN NEW;
            END IF;
        END IF;
    END IF;

    IF TG_OP = 'DELETE' THEN
        t_id := COALESCE(OLD.tenant_id, 1);
        IF TG_TABLE_NAME IN ('sales_invoice', 'purchase_invoice') THEN
            txn_date := COALESCE(OLD.invoice_date::DATE, OLD.created_at::DATE);
        ELSIF TG_TABLE_NAME = 'gl_voucher' THEN
            txn_date := OLD.voucher_date;
        ELSE
            txn_date := OLD.created_at::DATE;
        END IF;
    ELSE
        t_id := COALESCE(NEW.tenant_id, 1);
        IF TG_TABLE_NAME IN ('sales_invoice', 'purchase_invoice') THEN
            txn_date := COALESCE(NEW.invoice_date::DATE, NEW.created_at::DATE);
        ELSIF TG_TABLE_NAME = 'gl_voucher' THEN
            txn_date := NEW.voucher_date;
        ELSE
            txn_date := NEW.created_at::DATE;
        END IF;
    END IF;

    -- 1. Check Day Closure Lock
    -- It is locked only if there is a CLOSED shift AND there are NO OPEN shifts for the date.
    SELECT EXISTS (
        SELECT 1 FROM day_closure 
        WHERE tenant_id = t_id AND closure_date = txn_date AND status = 'CLOSED'
    ) AND NOT EXISTS (
        SELECT 1 FROM day_closure 
        WHERE tenant_id = t_id AND closure_date = txn_date AND status = 'OPEN'
    ) INTO v_is_locked;

    IF v_is_locked THEN
        RAISE EXCEPTION USING 
            ERRCODE = '45001',
            MESSAGE = 'CLOSED_PERIOD_VIOLATION: Cannot write or modify records. Day ' || txn_date || ' is already CLOSED.';
    END IF;

    -- 2. Check GST return lock
    SELECT EXISTS (
        SELECT 1 FROM gst_return_period
        WHERE tenant_id = t_id 
          AND return_year = EXTRACT(YEAR FROM txn_date)::INTEGER 
          AND return_month = EXTRACT(MONTH FROM txn_date)::INTEGER
          AND snapshot_locked = TRUE
    ) INTO v_is_locked;

    IF v_is_locked THEN
        RAISE EXCEPTION USING 
            ERRCODE = '45002',
            MESSAGE = 'CLOSED_PERIOD_VIOLATION: Cannot write or modify records. GST return period for ' || txn_date || ' is locked/filed.';
    END IF;

    -- 3. Check Financial Year Lock
    SELECT EXISTS (
        SELECT 1 FROM financial_year_lock
        WHERE tenant_id = t_id
          AND txn_date >= fy_start
          AND txn_date <= fy_end
          AND is_locked = TRUE
    ) INTO v_is_locked;

    IF v_is_locked THEN
        RAISE EXCEPTION USING 
            ERRCODE = '45003',
            MESSAGE = 'CLOSED_PERIOD_VIOLATION: Cannot write or modify records. Financial Year is locked.';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
