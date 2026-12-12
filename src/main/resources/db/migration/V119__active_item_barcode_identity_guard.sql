CREATE OR REPLACE FUNCTION fn_guard_active_item_barcode_identity()
RETURNS TRIGGER AS $$
DECLARE
    lock_key TEXT;
BEGIN
    IF NEW.is_active AND NEW.barcode IS NOT NULL AND btrim(NEW.barcode) <> '' THEN
        lock_key := 'item-barcode:' || NEW.tenant_id || ':' || lower(btrim(NEW.barcode));
        PERFORM pg_advisory_xact_lock(hashtextextended(lock_key, 0));
        IF EXISTS (
            SELECT 1 FROM item i
             WHERE i.tenant_id = NEW.tenant_id
               AND i.is_active
               AND lower(btrim(i.barcode)) = lower(btrim(NEW.barcode))
               AND i.id <> COALESCE(NEW.id, -1)
        ) OR EXISTS (
            SELECT 1 FROM item_variant v
             WHERE v.tenant_id = NEW.tenant_id
               AND v.is_active
               AND lower(btrim(v.barcode)) = lower(btrim(NEW.barcode))
        ) THEN
            RAISE EXCEPTION 'Duplicate active item barcode %', NEW.barcode USING ERRCODE = '23505';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_guard_active_item_barcode_identity ON item;
CREATE TRIGGER trg_guard_active_item_barcode_identity
    BEFORE INSERT OR UPDATE OF tenant_id, barcode, is_active ON item
    FOR EACH ROW EXECUTE FUNCTION fn_guard_active_item_barcode_identity();

CREATE OR REPLACE FUNCTION fn_guard_active_variant_cross_item_barcode()
RETURNS TRIGGER AS $$
DECLARE
    lock_key TEXT;
BEGIN
    IF NEW.is_active AND NEW.barcode IS NOT NULL AND btrim(NEW.barcode) <> '' THEN
        lock_key := 'item-barcode:' || NEW.tenant_id || ':' || lower(btrim(NEW.barcode));
        PERFORM pg_advisory_xact_lock(hashtextextended(lock_key, 0));
        IF EXISTS (
            SELECT 1 FROM item i
             WHERE i.tenant_id = NEW.tenant_id
               AND i.is_active
               AND lower(btrim(i.barcode)) = lower(btrim(NEW.barcode))
        ) THEN
            RAISE EXCEPTION 'Duplicate active item/variant barcode %', NEW.barcode USING ERRCODE = '23505';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_guard_active_variant_cross_item_barcode ON item_variant;
CREATE TRIGGER trg_guard_active_variant_cross_item_barcode
    BEFORE INSERT OR UPDATE OF tenant_id, barcode, is_active ON item_variant
    FOR EACH ROW EXECUTE FUNCTION fn_guard_active_variant_cross_item_barcode();
