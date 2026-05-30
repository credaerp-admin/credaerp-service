-- =============================================================================
-- V51: GST evidence, e-invoice outbox, prescription retention, and expiry block
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- -----------------------------------------------------------------------------
-- 1. Immutable, versioned GST filing snapshots
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS gst_return_snapshot_version (
    id              BIGSERIAL PRIMARY KEY,
    tenant_id       INTEGER NOT NULL DEFAULT 1,
    gstin           VARCHAR(20) NOT NULL,
    filing_period   VARCHAR(20) NOT NULL,
    return_type     VARCHAR(20) NOT NULL,
    version_no      INTEGER NOT NULL,
    status          VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    json_payload    JSONB NOT NULL,
    json_sha256     VARCHAR(64) NOT NULL,
    portal_ack_no   VARCHAR(120),
    portal_ref_id   VARCHAR(120),
    filed_at        TIMESTAMP,
    created_by      INTEGER REFERENCES app_user(id),
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    previous_hash   VARCHAR(64),
    current_hash    VARCHAR(64),
    UNIQUE (tenant_id, filing_period, return_type, version_no)
);

CREATE INDEX IF NOT EXISTS idx_gst_snapshot_version_period
    ON gst_return_snapshot_version (tenant_id, filing_period, return_type, version_no DESC);

CREATE OR REPLACE FUNCTION fn_hash_gst_snapshot_version()
RETURNS TRIGGER AS $$
DECLARE
    prev_hash VARCHAR(64);
    payload TEXT;
BEGIN
    PERFORM pg_advisory_xact_lock(771101, NEW.tenant_id);

    SELECT current_hash
      INTO prev_hash
      FROM gst_return_snapshot_version
     WHERE tenant_id = NEW.tenant_id
       AND filing_period = NEW.filing_period
       AND return_type = NEW.return_type
     ORDER BY version_no DESC, id DESC
     LIMIT 1
     FOR UPDATE;

    NEW.json_sha256 := encode(digest(NEW.json_payload::text, 'sha256'), 'hex');
    NEW.previous_hash := COALESCE(prev_hash, encode(digest('GST-SNAPSHOT-GENESIS', 'sha256'), 'hex'));
    payload := CONCAT(NEW.tenant_id, '|', NEW.gstin, '|', NEW.filing_period, '|',
                      NEW.return_type, '|', NEW.version_no, '|', NEW.status, '|',
                      NEW.json_sha256, '|', NEW.previous_hash);
    NEW.current_hash := encode(digest(payload, 'sha256'), 'hex');
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_hash_gst_snapshot_version ON gst_return_snapshot_version;
CREATE TRIGGER trg_hash_gst_snapshot_version
    BEFORE INSERT ON gst_return_snapshot_version
    FOR EACH ROW
    EXECUTE FUNCTION fn_hash_gst_snapshot_version();

CREATE OR REPLACE FUNCTION fn_block_gst_snapshot_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'GST_SNAPSHOT_IMMUTABLE: create a new snapshot version instead of updating/deleting';
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_block_gst_snapshot_mutation ON gst_return_snapshot_version;
CREATE TRIGGER trg_block_gst_snapshot_mutation
    BEFORE UPDATE OR DELETE ON gst_return_snapshot_version
    FOR EACH ROW
    EXECUTE FUNCTION fn_block_gst_snapshot_mutation();

-- -----------------------------------------------------------------------------
-- 2. E-invoice/e-way outbox with idempotency and immutable evidence hashes
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS einvoice_outbox (
    id                BIGSERIAL PRIMARY KEY,
    tenant_id         INTEGER NOT NULL DEFAULT 1,
    sales_invoice_id  INTEGER NOT NULL REFERENCES sales_invoice(id),
    invoice_no        VARCHAR(100) NOT NULL,
    idempotency_key   UUID NOT NULL DEFAULT gen_random_uuid(),
    action_type       VARCHAR(30) NOT NULL DEFAULT 'GENERATE_IRN',
    status            VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    attempt_count     INTEGER NOT NULL DEFAULT 0,
    next_attempt_at   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    request_payload   JSONB,
    response_payload  JSONB,
    request_sha256    VARCHAR(64),
    response_sha256   VARCHAR(64),
    irn               VARCHAR(100),
    ack_no            VARCHAR(100),
    ack_date          TIMESTAMP,
    signed_qr_sha256  VARCHAR(64),
    last_error        TEXT,
    created_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (tenant_id, sales_invoice_id, action_type),
    UNIQUE (tenant_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_einvoice_outbox_pending
    ON einvoice_outbox (tenant_id, status, next_attempt_at)
    WHERE status IN ('PENDING', 'RETRY');

CREATE OR REPLACE FUNCTION fn_hash_einvoice_outbox_payloads()
RETURNS TRIGGER AS $$
BEGIN
    IF NEW.request_payload IS NOT NULL THEN
        NEW.request_sha256 := encode(digest(NEW.request_payload::text, 'sha256'), 'hex');
    END IF;
    IF NEW.response_payload IS NOT NULL THEN
        NEW.response_sha256 := encode(digest(NEW.response_payload::text, 'sha256'), 'hex');
    END IF;
    NEW.updated_at := CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_hash_einvoice_outbox_payloads ON einvoice_outbox;
CREATE TRIGGER trg_hash_einvoice_outbox_payloads
    BEFORE INSERT OR UPDATE ON einvoice_outbox
    FOR EACH ROW
    EXECUTE FUNCTION fn_hash_einvoice_outbox_payloads();

-- -----------------------------------------------------------------------------
-- 3. Immutable prescription attachment evidence store
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS prescription_attachment (
    id                  BIGSERIAL PRIMARY KEY,
    tenant_id           INTEGER NOT NULL DEFAULT 1,
    sales_invoice_id    INTEGER REFERENCES sales_invoice(id),
    customer_id         INTEGER REFERENCES customer(id),
    doctor_name         VARCHAR(255) NOT NULL,
    doctor_reg_no       VARCHAR(120),
    patient_name        VARCHAR(255) NOT NULL,
    patient_address     TEXT,
    rx_number           VARCHAR(120) NOT NULL,
    prescription_date   DATE NOT NULL,
    schedule_code       VARCHAR(20) NOT NULL,
    storage_uri         TEXT NOT NULL,
    file_sha256         VARCHAR(64) NOT NULL,
    mime_type           VARCHAR(120),
    file_size_bytes     BIGINT,
    retained_until      DATE NOT NULL,
    created_by          INTEGER REFERENCES app_user(id),
    created_at          TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (tenant_id, schedule_code, rx_number, file_sha256)
);

CREATE INDEX IF NOT EXISTS idx_prescription_attachment_retention
    ON prescription_attachment (tenant_id, retained_until, schedule_code);

CREATE OR REPLACE FUNCTION fn_block_prescription_attachment_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'PRESCRIPTION_ATTACHMENT_IMMUTABLE: prescription evidence is append-only';
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_block_prescription_attachment_mutation ON prescription_attachment;
CREATE TRIGGER trg_block_prescription_attachment_mutation
    BEFORE UPDATE OR DELETE ON prescription_attachment
    FOR EACH ROW
    EXECUTE FUNCTION fn_block_prescription_attachment_mutation();

CREATE TABLE IF NOT EXISTS controlled_drug_dispense_guard (
    id                 BIGSERIAL PRIMARY KEY,
    tenant_id          INTEGER NOT NULL DEFAULT 1,
    schedule_code      VARCHAR(20) NOT NULL,
    rx_number          VARCHAR(120) NOT NULL,
    patient_key        VARCHAR(160) NOT NULL,
    doctor_reg_no      VARCHAR(120),
    item_id            INTEGER NOT NULL REFERENCES item(id),
    first_invoice_id   INTEGER REFERENCES sales_invoice(id),
    last_invoice_id    INTEGER REFERENCES sales_invoice(id),
    dispense_count     INTEGER NOT NULL DEFAULT 1,
    quantity_total     INTEGER NOT NULL DEFAULT 0,
    max_refills        INTEGER NOT NULL DEFAULT 0,
    last_dispensed_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    status             VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    UNIQUE (tenant_id, schedule_code, rx_number, patient_key, item_id)
);

CREATE TABLE IF NOT EXISTS controlled_drug_anomaly (
    id             BIGSERIAL PRIMARY KEY,
    tenant_id      INTEGER NOT NULL DEFAULT 1,
    severity       VARCHAR(20) NOT NULL,
    anomaly_type   VARCHAR(80) NOT NULL,
    reference_no   VARCHAR(120),
    detail         TEXT NOT NULL,
    detected_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    resolved       BOOLEAN NOT NULL DEFAULT FALSE,
    resolved_at    TIMESTAMP
);

-- -----------------------------------------------------------------------------
-- 4. Hard DB-level expired batch sale block
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_block_expired_sale_item()
RETURNS TRIGGER AS $$
DECLARE
    sale_ts TIMESTAMP;
BEGIN
    IF NEW.expiry_date IS NULL THEN
        RETURN NEW;
    END IF;

    SELECT invoice_date
      INTO sale_ts
      FROM sales_invoice
     WHERE id = NEW.sales_id
       AND tenant_id = NEW.tenant_id;

    IF sale_ts IS NOT NULL AND NEW.expiry_date < sale_ts::DATE THEN
        RAISE EXCEPTION
            'EXPIRED_BATCH_SALE_BLOCKED: item %, batch %, expiry %, sale date %',
            NEW.item_id, NEW.batch_no, NEW.expiry_date, sale_ts::DATE;
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_block_expired_sale_item ON sales_item;
CREATE TRIGGER trg_block_expired_sale_item
    BEFORE INSERT OR UPDATE ON sales_item
    FOR EACH ROW
    EXECUTE FUNCTION fn_block_expired_sale_item();

-- -----------------------------------------------------------------------------
-- 5. Batch recall traceability
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS batch_recall_event (
    id              BIGSERIAL PRIMARY KEY,
    tenant_id       INTEGER NOT NULL DEFAULT 1,
    item_id         INTEGER NOT NULL REFERENCES item(id),
    batch_id        INTEGER REFERENCES item_batch(id),
    batch_no        VARCHAR(120) NOT NULL,
    recall_reason   TEXT NOT NULL,
    severity        VARCHAR(20) NOT NULL DEFAULT 'HIGH',
    initiated_by    INTEGER REFERENCES app_user(id),
    initiated_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    closed_at       TIMESTAMP,
    status          VARCHAR(30) NOT NULL DEFAULT 'OPEN'
);

CREATE INDEX IF NOT EXISTS idx_batch_recall_event_batch
    ON batch_recall_event (tenant_id, item_id, batch_no, status);

