-- ============================================================
-- V113 — Include other_charges in fn_validate_purchase_total()
--   purchase_invoice.net_amount = SUM(purchase_item.net_amount)
--                                 + COALESCE(other_charges, 0)
--                                 + COALESCE(round_off, 0)
--   Fixes Financial Integrity Violation when purchase bills include
--   post-tax charges such as bundling, packing, or freight charges.
-- ============================================================

CREATE OR REPLACE FUNCTION public.fn_validate_purchase_total()
RETURNS TRIGGER AS $$
DECLARE
    v_sum_items      NUMERIC(18,2);
    v_invoice_id     INT;
    v_tenant_id      INT;
    v_invoice_net    NUMERIC(18,2);
    v_round_off      NUMERIC(18,2);
    v_other_charges  NUMERIC(18,2);
BEGIN
    IF (TG_OP = 'DELETE') THEN
        v_invoice_id := OLD.purchase_id;
        v_tenant_id  := OLD.tenant_id;
    ELSE
        v_invoice_id := NEW.purchase_id;
        v_tenant_id  := NEW.tenant_id;
    END IF;

    SELECT net_amount, COALESCE(round_off, 0), COALESCE(other_charges, 0)
      INTO v_invoice_net, v_round_off, v_other_charges
      FROM purchase_invoice
     WHERE id = v_invoice_id AND tenant_id = v_tenant_id;

    -- Only validate if the header exists (allows orphan cleanup without error)
    IF v_invoice_net IS NULL THEN
        RETURN NULL;
    END IF;

    SELECT COALESCE(SUM(net_amount), 0)
      INTO v_sum_items
      FROM purchase_item
     WHERE purchase_id = v_invoice_id AND tenant_id = v_tenant_id;

    IF ABS((v_sum_items + v_other_charges + v_round_off) - v_invoice_net) > 0.1 THEN
        RAISE EXCEPTION
            'Financial Integrity Violation: Purchase invoice % total mismatch. '
            'Items sum (%) + Other charges (%) + Rounding (%) vs Invoice net (%)',
            v_invoice_id, v_sum_items, v_other_charges, v_round_off, v_invoice_net;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;
