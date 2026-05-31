-- =============================================================================
-- V54: Pharmacy prescription evidence and refill enforcement
-- =============================================================================

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_prescription_attachment_sha256'
    ) THEN
        ALTER TABLE prescription_attachment
            ADD CONSTRAINT chk_prescription_attachment_sha256
            CHECK (file_sha256 ~ '^[0-9a-f]{64}$');
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_prescription_attachment_rx_patient
    ON prescription_attachment (tenant_id, schedule_code, rx_number, lower(trim(patient_name)));

CREATE OR REPLACE FUNCTION fn_require_prescription_attachment()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    required_schedule TEXT;
    patient_key TEXT;
BEGIN
    required_schedule := upper(coalesce(NEW.drug_schedule_name, ''));
    IF TG_TABLE_NAME = 'narcotics_register' THEN
        required_schedule := 'X';
    END IF;

    IF upper(coalesce(NEW.event_type, 'SALE')) <> 'SALE'
       OR required_schedule NOT IN ('H1', 'X') THEN
        RETURN NEW;
    END IF;

    IF NEW.rx_number IS NULL OR btrim(NEW.rx_number) = '' THEN
        RAISE EXCEPTION 'PRESCRIPTION_REQUIRED: RX number missing for schedule %', required_schedule;
    END IF;

    patient_key := lower(btrim(coalesce(NEW.patient_name, NEW.customer_name, '')));
    IF patient_key = '' THEN
        RAISE EXCEPTION 'PRESCRIPTION_REQUIRED: patient name missing for schedule % RX %',
            required_schedule, NEW.rx_number;
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM prescription_attachment pa
        WHERE pa.tenant_id = NEW.tenant_id
          AND pa.schedule_code = required_schedule
          AND pa.rx_number = NEW.rx_number
          AND lower(btrim(pa.patient_name)) = patient_key
    ) THEN
        RAISE EXCEPTION 'PRESCRIPTION_ATTACHMENT_REQUIRED: schedule %, RX %, patient %',
            required_schedule, NEW.rx_number, patient_key;
    END IF;

    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_h1_require_prescription_attachment ON h1_dispensing_register;
CREATE TRIGGER trg_h1_require_prescription_attachment
BEFORE INSERT ON h1_dispensing_register
FOR EACH ROW
EXECUTE FUNCTION fn_require_prescription_attachment();

DROP TRIGGER IF EXISTS trg_narcotics_require_prescription_attachment ON narcotics_register;
CREATE TRIGGER trg_narcotics_require_prescription_attachment
BEFORE INSERT ON narcotics_register
FOR EACH ROW
EXECUTE FUNCTION fn_require_prescription_attachment();

CREATE OR REPLACE FUNCTION fn_controlled_drug_guard_alert()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.dispense_count > NEW.max_refills + 1 THEN
        INSERT INTO controlled_drug_anomaly
            (tenant_id, severity, anomaly_type, reference_no, detail)
        VALUES
            (NEW.tenant_id, 'HIGH', 'REFILL_LIMIT_EXCEEDED', NEW.rx_number,
             format('Schedule % RX % patient % item % count % max_refills %',
                    NEW.schedule_code, NEW.rx_number, NEW.patient_key,
                    NEW.item_id, NEW.dispense_count, NEW.max_refills));
        RAISE EXCEPTION 'REFILL_LIMIT_EXCEEDED: schedule %, RX %, item %',
            NEW.schedule_code, NEW.rx_number, NEW.item_id;
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_controlled_drug_guard_alert ON controlled_drug_dispense_guard;
CREATE TRIGGER trg_controlled_drug_guard_alert
BEFORE INSERT OR UPDATE ON controlled_drug_dispense_guard
FOR EACH ROW
EXECUTE FUNCTION fn_controlled_drug_guard_alert();
