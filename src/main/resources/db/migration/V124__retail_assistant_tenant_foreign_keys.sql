-- Keep the local queue tenant-safe even if a future DAO or maintenance tool
-- writes a line directly. A line must belong to the same tenant as its header.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM retail_assistant_bill_line l
        LEFT JOIN retail_assistant_bill b
          ON b.id = l.bill_id AND b.tenant_id = l.tenant_id
        WHERE b.id IS NULL
    ) THEN
        RAISE EXCEPTION 'retail assistant line/header tenant mismatch exists';
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uq_retail_assistant_bill_tenant_id
    ON retail_assistant_bill (tenant_id, id);

ALTER TABLE retail_assistant_bill_line
    DROP CONSTRAINT IF EXISTS retail_assistant_bill_line_bill_id_fkey;

ALTER TABLE retail_assistant_bill_line
    ADD CONSTRAINT fk_retail_assistant_line_tenant_bill
    FOREIGN KEY (tenant_id, bill_id)
    REFERENCES retail_assistant_bill (tenant_id, id)
    ON DELETE CASCADE;
