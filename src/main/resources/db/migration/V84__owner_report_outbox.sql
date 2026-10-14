-- Durable owner report outbox.  Report generation and SMTP delivery are
-- deliberately decoupled from POS and day-closure transactions.
CREATE TABLE IF NOT EXISTS owner_report_job (
    id BIGSERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    business_date DATE NOT NULL,
    period_start TIMESTAMP NOT NULL,
    period_end TIMESTAMP NOT NULL,
    closure_id INTEGER REFERENCES day_closure(id),
    report_version VARCHAR(40) NOT NULL DEFAULT 'OWNER_OPERATIONS_V1',
    trigger_source VARCHAR(32) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    recipient VARCHAR(320) NOT NULL,
    provisional BOOLEAN NOT NULL DEFAULT FALSE,
    report_hash VARCHAR(128),
    retry_count INTEGER NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMP,
    last_error TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    generated_at TIMESTAMP,
    sent_at TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (tenant_id, business_date, report_version, recipient, provisional)
);
CREATE INDEX IF NOT EXISTS idx_owner_report_due
    ON owner_report_job (tenant_id, status, next_retry_at, business_date);

CREATE TABLE IF NOT EXISTS owner_report_artifact (
    id BIGSERIAL PRIMARY KEY,
    job_id BIGINT NOT NULL REFERENCES owner_report_job(id) ON DELETE CASCADE,
    artifact_type VARCHAR(16) NOT NULL,
    file_path TEXT NOT NULL,
    byte_size BIGINT NOT NULL,
    sha256 VARCHAR(128) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    retention_until TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_owner_report_artifact_job ON owner_report_artifact(job_id);

CREATE TABLE IF NOT EXISTS owner_report_attempt (
    id BIGSERIAL PRIMARY KEY,
    job_id BIGINT NOT NULL REFERENCES owner_report_job(id) ON DELETE CASCADE,
    attempt_no INTEGER NOT NULL,
    outcome VARCHAR(24) NOT NULL,
    error_code VARCHAR(64),
    diagnostic TEXT,
    started_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP,
    UNIQUE (job_id, attempt_no)
);

DROP TRIGGER IF EXISTS trg_owner_report_tenant_binding ON owner_report_job;
CREATE TRIGGER trg_owner_report_tenant_binding
BEFORE INSERT OR UPDATE ON owner_report_job
FOR EACH ROW EXECUTE FUNCTION appsec.enforce_tenant_binding();

DROP TRIGGER IF EXISTS trg_owner_report_artifact_tenant_binding ON owner_report_artifact;
-- Artifacts inherit tenant ownership through their job and are not exposed to
-- user-facing SQL queries; the job FK is the isolation boundary.
