CREATE TABLE IF NOT EXISTS ecg_case_review (
    id BIGSERIAL PRIMARY KEY,
    biz_request_id VARCHAR(80) NOT NULL UNIQUE,
    tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT',
    reviewer VARCHAR(64) NOT NULL,
    decision VARCHAR(24) NOT NULL,
    notes VARCHAR(1024),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_ecg_case_review_request_id ON ecg_case_review(biz_request_id);
CREATE INDEX IF NOT EXISTS idx_ecg_case_review_tenant_id ON ecg_case_review(tenant_id);

ALTER TABLE ecg_case_review ADD COLUMN IF NOT EXISTS tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT';
ALTER TABLE ecg_case_review ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

