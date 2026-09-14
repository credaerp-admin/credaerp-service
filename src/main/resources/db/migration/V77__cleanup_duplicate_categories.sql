-- V77: Cleanup duplicate/alias category names created by cloud sync.
-- Merges alias rows into canonical seeded categories and re-points items.

DO $$
DECLARE
    alias_name   TEXT;
    canonical_name TEXT;
    alias_id     INT;
    canonical_id INT;
    pair         TEXT[];
    pairs        TEXT[][] := ARRAY[
        ARRAY['ALLOPATHY',              'Allopathic'],
        ARRAY['ALLOPATHIC',             'Allopathic'],
        ARRAY['ALLOPATHIC MEDICINE',    'Allopathic'],
        ARRAY['AYURVEDA',               'Ayurvedic'],
        ARRAY['AYURVEDIC',              'Ayurvedic'],
        ARRAY['AYURVEDIC MEDICINE',     'Ayurvedic'],
        ARRAY['UNANI',                  'Ayurvedic'],
        ARRAY['HOMEOPATHY',             'Ayurvedic'],
        ARRAY['FMCG',                   'FMCG / Cosmetics'],
        ARRAY['COSMETICS',              'FMCG / Cosmetics'],
        ARRAY['FMCG/COSMETICS',         'FMCG / Cosmetics'],
        ARRAY['OTC',                    'FMCG / Cosmetics'],
        ARRAY['SURGICAL',               'Surgicals & Disposables'],
        ARRAY['SURGICALS',              'Surgicals & Disposables'],
        ARRAY['SURGICAL & DISPOSABLES', 'Surgicals & Disposables'],
        ARRAY['VETERINARY',             'Veterinary'],
        ARRAY['VETERINARY MEDICINE',    'Veterinary']
    ];
BEGIN
    FOREACH pair SLICE 1 IN ARRAY pairs LOOP
        alias_name     := pair[1];
        canonical_name := pair[2];

        -- Find canonical category (seeded, no parent)
        SELECT id INTO canonical_id FROM category
        WHERE name = canonical_name AND parent_id IS NULL
        LIMIT 1;

        IF canonical_id IS NULL THEN
            CONTINUE; -- canonical doesn't exist, skip
        END IF;

        -- Find alias category row (different id, any tenant)
        FOR alias_id IN
            SELECT id FROM category
            WHERE UPPER(TRIM(name)) = alias_name
              AND id <> canonical_id
        LOOP
            -- Re-point items
            UPDATE item SET category_id = canonical_id WHERE category_id = alias_id;
            -- Re-point sub-categories
            UPDATE category SET parent_id = canonical_id WHERE parent_id = alias_id;
            -- Delete the alias row
            DELETE FROM category WHERE id = alias_id;
            RAISE NOTICE 'Deleted alias category "%" (id=%) → merged into "%" (id=%)',
                alias_name, alias_id, canonical_name, canonical_id;
        END LOOP;
    END LOOP;

    -- Normalise medicine_master.category_name to canonical names
    UPDATE medicine_master SET category_name = 'Allopathic'
        WHERE UPPER(TRIM(category_name)) IN ('ALLOPATHY','ALLOPATHIC','ALLOPATHIC MEDICINE');
    UPDATE medicine_master SET category_name = 'Ayurvedic'
        WHERE UPPER(TRIM(category_name)) IN ('AYURVEDA','AYURVEDIC','AYURVEDIC MEDICINE','UNANI','HOMEOPATHY');
    UPDATE medicine_master SET category_name = 'FMCG / Cosmetics'
        WHERE UPPER(TRIM(category_name)) IN ('FMCG','COSMETICS','FMCG/COSMETICS','OTC');
    UPDATE medicine_master SET category_name = 'Surgicals & Disposables'
        WHERE UPPER(TRIM(category_name)) IN ('SURGICAL','SURGICALS','SURGICAL & DISPOSABLES');
    UPDATE medicine_master SET category_name = 'Veterinary'
        WHERE UPPER(TRIM(category_name)) IN ('VETERINARY','VETERINARY MEDICINE');
END $$;
