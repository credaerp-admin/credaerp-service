-- V88: Fix Item Pack Size and Expiry Risk Valuation
-- Ensures item.pack_size is correctly derived from net_content (e.g. 7 tabs -> 7)
-- so that inventory quantities stored in net base units (tablets) are properly
-- converted to pack/strip counts for expiry valuation and inventory reporting.

DO $$
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM item LOOP
        PERFORM set_config('app.tenant_id', t_id::text, true);

        UPDATE item
        SET pack_size = CASE
            WHEN pack_size IS NOT NULL AND pack_size > 1 THEN pack_size
            WHEN ratio IS NOT NULL AND ratio > 1 THEN ratio
            WHEN net_content ~* '^\s*[0-9]+(?:\.[0-9]+)?\s*$'
              THEN (substring(net_content from '[0-9]+(?:\.[0-9]+)?'))::numeric
            WHEN net_content ~* '(?i)[0-9]+\s*[xX*]\s*([0-9]+(?:\.[0-9]+)?)'
              THEN (substring(net_content from '(?i)[0-9]+\s*[xX*]\s*([0-9]+(?:\.[0-9]+)?)'))::numeric
            WHEN net_content ~* '(?i)(?:strip of\s+)?([0-9]+(?:\.[0-9]+)?)\s*(?:tab|cap|pill|pc|tablet|capsule|strip|''s)'
              THEN (substring(net_content from '(?i)(?:strip of\s+)?([0-9]+(?:\.[0-9]+)?)\s*(?:tab|cap|pill|pc|tablet|capsule|strip|''s)'))::numeric
            WHEN net_content ~* '^[0-9]+(?:\.[0-9]+)?' AND net_content ~* '(?i)(tab|cap|pill|strip|pc)'
              THEN (substring(net_content from '^[0-9]+(?:\.[0-9]+)?'))::numeric
            ELSE 1.0
        END
        WHERE tenant_id = t_id AND (pack_size IS NULL OR pack_size <= 1);

        UPDATE item
        SET unit_purchase_price = CASE
                WHEN COALESCE(purchase_rate, 0) > 0 AND COALESCE(pack_size, 1) > 0
                THEN purchase_rate / pack_size
                ELSE purchase_rate
            END,
            unit_sale_price = CASE
                WHEN COALESCE(selling_rate, 0) > 0 AND COALESCE(pack_size, 1) > 0
                THEN selling_rate / pack_size
                ELSE selling_rate
            END,
            purchase_pack_price = purchase_rate,
            sale_pack_price = selling_rate
        WHERE tenant_id = t_id AND pack_size > 1;
    END LOOP;
END $$;
