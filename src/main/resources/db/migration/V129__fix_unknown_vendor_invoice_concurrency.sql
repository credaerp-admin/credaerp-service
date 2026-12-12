-- A vendor invoice without a matched vendor is still an identity within the
-- tenant. PostgreSQL UNIQUE indexes otherwise allow multiple NULL vendor_ids.
DROP INDEX IF EXISTS uq_purchase_invoice_tenant_vendor_invoice;

CREATE UNIQUE INDEX uq_purchase_invoice_tenant_vendor_invoice
    ON purchase_invoice (tenant_id, COALESCE(vendor_id, 0), lower(btrim(vendor_invoice_no)))
    WHERE vendor_invoice_no IS NOT NULL AND btrim(vendor_invoice_no) <> '';

CREATE OR REPLACE FUNCTION fn_guard_procurement_identity_duplicates()
RETURNS TRIGGER AS $$
DECLARE
    lock_key TEXT;
BEGIN
    IF NEW.vendor_invoice_no IS NOT NULL AND btrim(NEW.vendor_invoice_no) <> '' THEN
        lock_key := 'purchase:' || NEW.tenant_id || ':' || COALESCE(NEW.vendor_id, 0)
                || ':' || lower(btrim(NEW.vendor_invoice_no));
        PERFORM pg_advisory_xact_lock(hashtextextended(lock_key, 0));
        IF EXISTS (
            SELECT 1 FROM purchase_invoice p
             WHERE p.tenant_id = NEW.tenant_id
               AND p.vendor_id IS NOT DISTINCT FROM NEW.vendor_id
               AND lower(btrim(p.vendor_invoice_no)) = lower(btrim(NEW.vendor_invoice_no))
               AND p.id <> COALESCE(NEW.id, -1)
        ) THEN
            RAISE EXCEPTION 'Duplicate vendor invoice %', NEW.vendor_invoice_no
                USING ERRCODE = '23505';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
