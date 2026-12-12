-- Advisory-lock rechecks alone can miss an uncommitted concurrent row under
-- PostgreSQL MVCC. Unique indexes and a cross-table registry provide the
-- database-owned identity guarantee required by procurement retries.

CREATE UNIQUE INDEX IF NOT EXISTS uq_purchase_invoice_tenant_vendor_invoice
    ON purchase_invoice (tenant_id, vendor_id, lower(btrim(vendor_invoice_no)))
    WHERE vendor_invoice_no IS NOT NULL AND btrim(vendor_invoice_no) <> '';

CREATE UNIQUE INDEX IF NOT EXISTS uq_active_variant_tenant_barcode
    ON item_variant (tenant_id, lower(btrim(barcode)))
    WHERE is_active AND barcode IS NOT NULL AND btrim(barcode) <> '';

CREATE UNIQUE INDEX IF NOT EXISTS uq_active_variant_tenant_sku
    ON item_variant (tenant_id, lower(btrim(sku)))
    WHERE is_active AND sku IS NOT NULL AND btrim(sku) <> '';

CREATE TABLE IF NOT EXISTS active_barcode_identity (
    tenant_id INTEGER NOT NULL,
    barcode_key TEXT NOT NULL,
    item_id INTEGER,
    variant_id INTEGER,
    PRIMARY KEY (tenant_id, barcode_key),
    CHECK ((item_id IS NULL) <> (variant_id IS NULL))
);

INSERT INTO active_barcode_identity (tenant_id, barcode_key, item_id)
SELECT tenant_id, lower(btrim(barcode)), id
FROM item
WHERE is_active AND barcode IS NOT NULL AND btrim(barcode) <> '';

INSERT INTO active_barcode_identity (tenant_id, barcode_key, variant_id)
SELECT tenant_id, lower(btrim(barcode)), id
FROM item_variant
WHERE is_active AND barcode IS NOT NULL AND btrim(barcode) <> '';

CREATE OR REPLACE FUNCTION fn_claim_active_barcode_identity(
    p_tenant_id INTEGER,
    p_barcode TEXT,
    p_item_id INTEGER,
    p_variant_id INTEGER
) RETURNS VOID
LANGUAGE plpgsql
AS $$
DECLARE
    owner_item_id INTEGER;
    owner_variant_id INTEGER;
BEGIN
    INSERT INTO active_barcode_identity (tenant_id, barcode_key, item_id, variant_id)
    VALUES (p_tenant_id, lower(btrim(p_barcode)), p_item_id, p_variant_id)
    ON CONFLICT DO NOTHING;

    IF NOT FOUND THEN
        SELECT item_id, variant_id
          INTO owner_item_id, owner_variant_id
          FROM active_barcode_identity
         WHERE tenant_id = p_tenant_id
           AND barcode_key = lower(btrim(p_barcode));
        IF owner_item_id IS DISTINCT FROM p_item_id
           OR owner_variant_id IS DISTINCT FROM p_variant_id THEN
            RAISE EXCEPTION 'Duplicate active item/variant barcode %', p_barcode
                USING ERRCODE = '23505';
        END IF;
    END IF;
END;
$$;

CREATE OR REPLACE FUNCTION fn_guard_active_item_barcode_identity()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE' OR (TG_OP = 'UPDATE' AND OLD.is_active
            AND OLD.barcode IS NOT NULL AND btrim(OLD.barcode) <> ''
            AND (NOT NEW.is_active OR lower(btrim(NEW.barcode)) IS DISTINCT FROM lower(btrim(OLD.barcode)))) THEN
        DELETE FROM active_barcode_identity
         WHERE tenant_id = OLD.tenant_id
           AND barcode_key = lower(btrim(OLD.barcode))
           AND item_id = OLD.id;
    END IF;
    IF TG_OP = 'DELETE' THEN RETURN OLD; END IF;
    IF NEW.is_active AND NEW.barcode IS NOT NULL AND btrim(NEW.barcode) <> '' THEN
        PERFORM fn_claim_active_barcode_identity(NEW.tenant_id, NEW.barcode, NEW.id, NULL);
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION fn_guard_active_variant_cross_item_barcode()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE' OR (TG_OP = 'UPDATE' AND OLD.is_active
            AND OLD.barcode IS NOT NULL AND btrim(OLD.barcode) <> ''
            AND (NOT NEW.is_active OR lower(btrim(NEW.barcode)) IS DISTINCT FROM lower(btrim(OLD.barcode)))) THEN
        DELETE FROM active_barcode_identity
         WHERE tenant_id = OLD.tenant_id
           AND barcode_key = lower(btrim(OLD.barcode))
           AND variant_id = OLD.id;
    END IF;
    IF TG_OP = 'DELETE' THEN RETURN OLD; END IF;
    IF NEW.is_active AND NEW.barcode IS NOT NULL AND btrim(NEW.barcode) <> '' THEN
        PERFORM fn_claim_active_barcode_identity(NEW.tenant_id, NEW.barcode, NULL, NEW.id);
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_guard_active_item_barcode_identity ON item;
CREATE TRIGGER trg_guard_active_item_barcode_identity
    BEFORE INSERT OR UPDATE OF tenant_id, barcode, is_active OR DELETE ON item
    FOR EACH ROW EXECUTE FUNCTION fn_guard_active_item_barcode_identity();

DROP TRIGGER IF EXISTS trg_guard_active_variant_cross_item_barcode ON item_variant;
CREATE TRIGGER trg_guard_active_variant_cross_item_barcode
    BEFORE INSERT OR UPDATE OF tenant_id, barcode, is_active OR DELETE ON item_variant
    FOR EACH ROW EXECUTE FUNCTION fn_guard_active_variant_cross_item_barcode();
