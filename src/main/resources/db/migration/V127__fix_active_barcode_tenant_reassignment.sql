-- Correct registry ownership when an active item or variant changes tenant.
-- Also reconcile rows created before the registry triggers were installed.

DELETE FROM active_barcode_identity registry
WHERE NOT EXISTS (
    SELECT 1
    FROM item i
    WHERE i.id = registry.item_id
      AND i.tenant_id = registry.tenant_id
      AND i.is_active
      AND i.barcode IS NOT NULL
      AND btrim(i.barcode) <> ''
      AND lower(btrim(i.barcode)) = registry.barcode_key
) AND NOT EXISTS (
    SELECT 1
    FROM item_variant v
    WHERE v.id = registry.variant_id
      AND v.tenant_id = registry.tenant_id
      AND v.is_active
      AND v.barcode IS NOT NULL
      AND btrim(v.barcode) <> ''
      AND lower(btrim(v.barcode)) = registry.barcode_key
);

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM (
            SELECT tenant_id, lower(btrim(barcode)) AS barcode_key
            FROM item
            WHERE is_active AND barcode IS NOT NULL AND btrim(barcode) <> ''
            UNION ALL
            SELECT tenant_id, lower(btrim(barcode)) AS barcode_key
            FROM item_variant
            WHERE is_active AND barcode IS NOT NULL AND btrim(barcode) <> ''
        ) identities
        GROUP BY tenant_id, barcode_key
        HAVING COUNT(*) > 1
    ) THEN
        RAISE EXCEPTION 'Cannot reconcile active barcode registry: duplicate parent-item/variant barcode identity exists'
            USING ERRCODE = '23505';
    END IF;
END;
$$;

INSERT INTO active_barcode_identity (tenant_id, barcode_key, item_id)
SELECT tenant_id, lower(btrim(barcode)), id
FROM item
WHERE is_active AND barcode IS NOT NULL AND btrim(barcode) <> ''
ON CONFLICT DO NOTHING;

INSERT INTO active_barcode_identity (tenant_id, barcode_key, variant_id)
SELECT tenant_id, lower(btrim(barcode)), id
FROM item_variant
WHERE is_active AND barcode IS NOT NULL AND btrim(barcode) <> ''
ON CONFLICT DO NOTHING;

CREATE OR REPLACE FUNCTION fn_guard_active_item_barcode_identity()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE' OR (TG_OP = 'UPDATE' AND OLD.is_active
            AND OLD.barcode IS NOT NULL AND btrim(OLD.barcode) <> ''
            AND (OLD.tenant_id IS DISTINCT FROM NEW.tenant_id
                 OR NOT NEW.is_active
                 OR lower(btrim(NEW.barcode)) IS DISTINCT FROM lower(btrim(OLD.barcode)))) THEN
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
            AND (OLD.tenant_id IS DISTINCT FROM NEW.tenant_id
                 OR NOT NEW.is_active
                 OR lower(btrim(NEW.barcode)) IS DISTINCT FROM lower(btrim(OLD.barcode)))) THEN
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
