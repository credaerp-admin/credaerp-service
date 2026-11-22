-- V104: Promotional Offers Engine
-- Creates tables for managing retail promotional schemes:
-- BOGO, Buy X Get Y Free, Buy X Get Y% Off, and Flat Discounts.
-- Supports scoping by Item, Category, Brand, or Store-wide with schedule timelines.

CREATE TABLE IF NOT EXISTS promotion_offer (
    id SERIAL PRIMARY KEY,
    name VARCHAR(150) NOT NULL,
    description TEXT,
    offer_type VARCHAR(50) NOT NULL,        -- 'BOGO', 'BUY_X_GET_Y_FREE', 'BUY_X_GET_DISCOUNT_PERCENT', 'FLAT_DISCOUNT'
    applies_to VARCHAR(30) NOT NULL,        -- 'ALL_ITEMS', 'SPECIFIC_ITEM', 'CATEGORY', 'BRAND', 'CUSTOM_ITEMS'
    buy_quantity INTEGER NOT NULL DEFAULT 1 CHECK (buy_quantity > 0),
    get_quantity INTEGER NOT NULL DEFAULT 0 CHECK (get_quantity >= 0),
    discount_percent DECIMAL(5,2) DEFAULT 0 CHECK (discount_percent >= 0 AND discount_percent <= 100),
    flat_discount_amount DECIMAL(10,2) DEFAULT 0 CHECK (flat_discount_amount >= 0),
    min_bill_amount DECIMAL(10,2) DEFAULT 0,
    start_date DATE NOT NULL,
    end_date DATE,
    start_time TIME,
    end_time TIME,
    applicable_days VARCHAR(50) DEFAULT 'ALL', -- 'ALL' or comma-separated 'MON,TUE,WED,THU,FRI,SAT,SUN'
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    tenant_id INTEGER NOT NULL DEFAULT 1
);

CREATE INDEX IF NOT EXISTS idx_promotion_offer_tenant_active 
    ON promotion_offer (tenant_id, is_active, start_date, end_date);

-- Mapping table for offers targeted to specific items, categories, or brands
CREATE TABLE IF NOT EXISTS promotion_offer_target (
    id SERIAL PRIMARY KEY,
    offer_id INTEGER NOT NULL REFERENCES promotion_offer(id) ON DELETE CASCADE,
    target_type VARCHAR(30) NOT NULL,       -- 'ITEM', 'CATEGORY', 'BRAND'
    target_id INTEGER NOT NULL,             -- references item(id), category(id), or brand(id)
    tenant_id INTEGER NOT NULL DEFAULT 1,
    UNIQUE (offer_id, target_type, target_id, tenant_id)
);

CREATE INDEX IF NOT EXISTS idx_promotion_target_lookup 
    ON promotion_offer_target (tenant_id, target_type, target_id);

-- Optional seed permission or verification block
DO $$
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM role WHERE tenant_id IS NOT NULL LOOP
        PERFORM set_config('app.tenant_id', t_id::text, true);

        -- Give ADMIN and MANAGER access to promotions if role_permissions exists
        INSERT INTO role_permissions (role_id, permission_key, tenant_id)
        SELECT r.id, 'PROMOTIONS_MANAGE', t_id
        FROM role r
        WHERE r.name IN ('ADMIN', 'MANAGER') AND r.tenant_id = t_id
        ON CONFLICT (role_id, permission_key, tenant_id) DO NOTHING;
    END LOOP;
END $$;
