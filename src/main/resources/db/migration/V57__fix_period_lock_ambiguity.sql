-- Fix variable/column ambiguity in fn_verify_period_lock()
-- Rename the PL/pgSQL variable from is_locked to v_is_locked

CREATE OR REPLACE FUNCTION fn_verify_period_lock()
RETURNS TRIGGER AS $$
DECLARE
    txn_date DATE;
    t_id INTEGER;
    v_is_locked BOOLEAN;
BEGIN
    -- Extract date and tenant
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
    SELECT EXISTS (
        SELECT 1 FROM day_closure 
        WHERE tenant_id = t_id AND closure_date = txn_date AND status = 'CLOSED'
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
