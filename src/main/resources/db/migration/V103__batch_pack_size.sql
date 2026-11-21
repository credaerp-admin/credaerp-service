-- V103__batch_pack_size.sql
-- Adds a per-batch pack_size to item_batch so each batch can carry its own
-- pack configuration independently of the current item master value.
--
-- Use case: Company changes pack size from 10 to 15 for a medicine.
-- Old stock (batch A) with 10-pack must still bill at ×10; new stock
-- (batch B) purchased with the new 15-pack config bills at ×15.
-- Without batch-level pack_size, changing item.pack_size breaks billing
-- of batches already in stock under the old configuration.

ALTER TABLE item_batch
    ADD COLUMN IF NOT EXISTS pack_size NUMERIC(12,4);

DO $$
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM item_batch WHERE tenant_id IS NOT NULL LOOP
        -- Set tenant context for appsec trigger compliance
        PERFORM set_config('app.tenant_id', t_id::text, true);

        -- Backfill: set each batch's pack_size from the item master at the time
        -- of migration (best available approximation for existing stock).
        UPDATE item_batch ib
        SET pack_size = COALESCE(NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1.0)
        FROM item i
        WHERE ib.item_id = i.id
          AND ib.tenant_id = i.tenant_id
          AND ib.tenant_id = t_id
          AND ib.pack_size IS NULL;

        -- Default any remaining nulls for this tenant to 1.0
        UPDATE item_batch 
        SET pack_size = 1.0 
        WHERE tenant_id = t_id AND pack_size IS NULL;
    END LOOP;
END $$;

