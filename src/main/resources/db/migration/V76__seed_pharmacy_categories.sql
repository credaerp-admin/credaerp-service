-- Seed standard pharmaceutical categories only if they don't exist
DO $$ 
DECLARE
    t_id INTEGER;
    v_allo_id INTEGER;
    v_ayur_id INTEGER;
    v_fmcg_id INTEGER;
    v_surg_id INTEGER;
    v_vet_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM company_settings WHERE tenant_id IS NOT NULL LOOP
        PERFORM set_config('app.tenant_id', t_id::text, true);

        -- 1. Insert Parents if not exist
        INSERT INTO category (name, tenant_id)
        SELECT 'Allopathic', t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Allopathic' AND tenant_id = t_id);
        
        INSERT INTO category (name, tenant_id)
        SELECT 'Ayurvedic', t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Ayurvedic' AND tenant_id = t_id);
        
        INSERT INTO category (name, tenant_id)
        SELECT 'FMCG / Cosmetics', t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'FMCG / Cosmetics' AND tenant_id = t_id);
        
        INSERT INTO category (name, tenant_id)
        SELECT 'Surgicals & Disposables', t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Surgicals & Disposables' AND tenant_id = t_id);
        
        INSERT INTO category (name, tenant_id)
        SELECT 'Veterinary', t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Veterinary' AND tenant_id = t_id);

        -- 2. Fetch Parent IDs
        SELECT id INTO v_allo_id FROM category WHERE name = 'Allopathic' AND parent_id IS NULL AND tenant_id = t_id LIMIT 1;
        SELECT id INTO v_ayur_id FROM category WHERE name = 'Ayurvedic' AND parent_id IS NULL AND tenant_id = t_id LIMIT 1;
        SELECT id INTO v_fmcg_id FROM category WHERE name = 'FMCG / Cosmetics' AND parent_id IS NULL AND tenant_id = t_id LIMIT 1;
        SELECT id INTO v_surg_id FROM category WHERE name = 'Surgicals & Disposables' AND parent_id IS NULL AND tenant_id = t_id LIMIT 1;

        -- 3. Insert Children
        -- Allopathic
        IF v_allo_id IS NOT NULL THEN
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Tablets', v_allo_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Tablets' AND parent_id = v_allo_id AND tenant_id = t_id);
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Capsules', v_allo_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Capsules' AND parent_id = v_allo_id AND tenant_id = t_id);
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Syrups & Suspensions', v_allo_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Syrups & Suspensions' AND parent_id = v_allo_id AND tenant_id = t_id);
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Injections & IV Fluids', v_allo_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Injections & IV Fluids' AND parent_id = v_allo_id AND tenant_id = t_id);
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Drops & Ointments', v_allo_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Drops & Ointments' AND parent_id = v_allo_id AND tenant_id = t_id);
        END IF;

        -- Ayurvedic
        IF v_ayur_id IS NOT NULL THEN
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Churna / Bhasma', v_ayur_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Churna / Bhasma' AND parent_id = v_ayur_id AND tenant_id = t_id);
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Arishta / Asava', v_ayur_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Arishta / Asava' AND parent_id = v_ayur_id AND tenant_id = t_id);
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Herbal Syrups', v_ayur_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Herbal Syrups' AND parent_id = v_ayur_id AND tenant_id = t_id);
        END IF;

        -- FMCG
        IF v_fmcg_id IS NOT NULL THEN
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Skin Care & Cosmetics', v_fmcg_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Skin Care & Cosmetics' AND parent_id = v_fmcg_id AND tenant_id = t_id);
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Soaps & Shampoos', v_fmcg_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Soaps & Shampoos' AND parent_id = v_fmcg_id AND tenant_id = t_id);
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Baby Care & Nutrition', v_fmcg_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Baby Care & Nutrition' AND parent_id = v_fmcg_id AND tenant_id = t_id);
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Oral Care', v_fmcg_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Oral Care' AND parent_id = v_fmcg_id AND tenant_id = t_id);
        END IF;

        -- Surgicals
        IF v_surg_id IS NOT NULL THEN
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Bandages & Dressings', v_surg_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Bandages & Dressings' AND parent_id = v_surg_id AND tenant_id = t_id);
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Syringes & Needles', v_surg_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Syringes & Needles' AND parent_id = v_surg_id AND tenant_id = t_id);
            INSERT INTO category (name, parent_id, tenant_id) SELECT 'Surgical Gloves', v_surg_id, t_id WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = 'Surgical Gloves' AND parent_id = v_surg_id AND tenant_id = t_id);
        END IF;
    END LOOP;
END $$;
