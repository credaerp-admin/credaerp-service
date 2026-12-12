CREATE TABLE IF NOT EXISTS smart_procurement_draft (
    id UUID PRIMARY KEY,
    tenant_id INTEGER NOT NULL,
    created_by INTEGER,
    status VARCHAR(24) NOT NULL DEFAULT 'REVIEW',
    source_file_path TEXT,
    payload JSONB NOT NULL,
    version INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_smart_procurement_draft_tenant_status
    ON smart_procurement_draft (tenant_id, status, updated_at DESC);

CREATE OR REPLACE FUNCTION fn_guard_procurement_identity_duplicates()
RETURNS TRIGGER AS $$
DECLARE
    lock_key TEXT;
BEGIN
    IF NEW.vendor_invoice_no IS NOT NULL AND btrim(NEW.vendor_invoice_no) <> '' AND NEW.vendor_id IS NOT NULL THEN
        lock_key := 'purchase:' || NEW.tenant_id || ':' || NEW.vendor_id || ':' || lower(btrim(NEW.vendor_invoice_no));
        PERFORM pg_advisory_xact_lock(hashtextextended(lock_key, 0));
        IF EXISTS (
            SELECT 1 FROM purchase_invoice p
             WHERE p.tenant_id = NEW.tenant_id
               AND p.vendor_id = NEW.vendor_id
               AND lower(btrim(p.vendor_invoice_no)) = lower(btrim(NEW.vendor_invoice_no))
               AND p.id <> COALESCE(NEW.id, -1)
        ) THEN
            RAISE EXCEPTION 'Duplicate vendor invoice % for vendor %', NEW.vendor_invoice_no, NEW.vendor_id
                USING ERRCODE = '23505';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_guard_procurement_identity_duplicates ON purchase_invoice;
CREATE TRIGGER trg_guard_procurement_identity_duplicates
    BEFORE INSERT OR UPDATE OF vendor_id, vendor_invoice_no ON purchase_invoice
    FOR EACH ROW EXECUTE FUNCTION fn_guard_procurement_identity_duplicates();

CREATE OR REPLACE FUNCTION fn_guard_active_variant_identity_duplicates()
RETURNS TRIGGER AS $$
DECLARE
    lock_key TEXT;
BEGIN
    IF NEW.is_active AND NEW.barcode IS NOT NULL AND btrim(NEW.barcode) <> '' THEN
        lock_key := 'variant-barcode:' || NEW.tenant_id || ':' || btrim(NEW.barcode);
        PERFORM pg_advisory_xact_lock(hashtextextended(lock_key, 0));
        IF EXISTS (SELECT 1 FROM item_variant v WHERE v.tenant_id = NEW.tenant_id
                  AND v.is_active AND btrim(v.barcode) = btrim(NEW.barcode)
                  AND v.id <> COALESCE(NEW.id, -1)) THEN
            RAISE EXCEPTION 'Duplicate active variant barcode %', NEW.barcode USING ERRCODE = '23505';
        END IF;
    END IF;
    IF NEW.is_active AND NEW.sku IS NOT NULL AND btrim(NEW.sku) <> '' THEN
        lock_key := 'variant-sku:' || NEW.tenant_id || ':' || lower(btrim(NEW.sku));
        PERFORM pg_advisory_xact_lock(hashtextextended(lock_key, 0));
        IF EXISTS (SELECT 1 FROM item_variant v WHERE v.tenant_id = NEW.tenant_id
                  AND v.is_active AND lower(btrim(v.sku)) = lower(btrim(NEW.sku))
                  AND v.id <> COALESCE(NEW.id, -1)) THEN
            RAISE EXCEPTION 'Duplicate active variant SKU %', NEW.sku USING ERRCODE = '23505';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_guard_active_variant_identity_duplicates ON item_variant;
CREATE TRIGGER trg_guard_active_variant_identity_duplicates
    BEFORE INSERT OR UPDATE OF tenant_id, barcode, sku, is_active ON item_variant
    FOR EACH ROW EXECUTE FUNCTION fn_guard_active_variant_identity_duplicates();
