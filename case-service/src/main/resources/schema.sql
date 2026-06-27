CREATE TABLE IF NOT EXISTS ecg_case_result (
    id BIGSERIAL PRIMARY KEY,
    biz_request_id VARCHAR(80) NOT NULL UNIQUE,
    patient_id VARCHAR(80) NOT NULL,
    device_id VARCHAR(80),
    tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT',
    sampling_rate INT NOT NULL,
    lead_names VARCHAR(255) NOT NULL,
    signal_hash VARCHAR(128) NOT NULL,
    predicted_class VARCHAR(16),
    predicted_label VARCHAR(128),
    confidence DOUBLE PRECISION,
    rejected BOOLEAN,
    risk_level VARCHAR(16),
    latency_ms INT,
    model_version VARCHAR(64),
    source_type VARCHAR(64),
    status VARCHAR(24) NOT NULL,
    error_message TEXT,
    version INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS ecg_case_signal (
    id BIGSERIAL PRIMARY KEY,
    biz_request_id VARCHAR(80) NOT NULL UNIQUE,
    tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT',
    sampling_rate INT,
    lead_names VARCHAR(255),
    signal_data TEXT,
    mongo_id VARCHAR(64),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE ecg_case_result ADD COLUMN IF NOT EXISTS version INT NOT NULL DEFAULT 0;
ALTER TABLE ecg_case_result ADD COLUMN IF NOT EXISTS device_id VARCHAR(80);
ALTER TABLE ecg_case_result ADD COLUMN IF NOT EXISTS source_type VARCHAR(64);
ALTER TABLE ecg_case_result ADD COLUMN IF NOT EXISTS created_by VARCHAR(50);
ALTER TABLE ecg_case_result ADD COLUMN IF NOT EXISTS tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT';
ALTER TABLE ecg_case_result ALTER COLUMN error_message TYPE TEXT;
ALTER TABLE ecg_case_result ADD COLUMN IF NOT EXISTS final_class VARCHAR(16);
ALTER TABLE ecg_case_result ADD COLUMN IF NOT EXISTS final_label VARCHAR(128);
ALTER TABLE ecg_case_result ADD COLUMN IF NOT EXISTS final_risk_level VARCHAR(16);
ALTER TABLE ecg_case_result ADD COLUMN IF NOT EXISTS doctor_comment TEXT;
ALTER TABLE ecg_case_signal ADD COLUMN IF NOT EXISTS tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT';
ALTER TABLE ecg_case_signal ADD COLUMN IF NOT EXISTS sampling_rate INT;
ALTER TABLE ecg_case_signal ADD COLUMN IF NOT EXISTS lead_names VARCHAR(255);
ALTER TABLE ecg_case_signal ADD COLUMN IF NOT EXISTS signal_data TEXT;
ALTER TABLE ecg_case_signal ADD COLUMN IF NOT EXISTS mongo_id VARCHAR(64);
ALTER TABLE ecg_case_signal ALTER COLUMN signal_data DROP NOT NULL;

CREATE INDEX IF NOT EXISTS idx_ecg_case_result_patient_id ON ecg_case_result(patient_id);
CREATE INDEX IF NOT EXISTS idx_ecg_case_result_device_id ON ecg_case_result(device_id);
CREATE INDEX IF NOT EXISTS idx_ecg_case_result_status ON ecg_case_result(status);
CREATE INDEX IF NOT EXISTS idx_ecg_case_result_tenant_id ON ecg_case_result(tenant_id);
CREATE INDEX IF NOT EXISTS idx_ecg_case_signal_request_id ON ecg_case_signal(biz_request_id);
CREATE INDEX IF NOT EXISTS idx_ecg_case_signal_tenant_id ON ecg_case_signal(tenant_id);
CREATE INDEX IF NOT EXISTS idx_ecg_case_signal_mongo_id ON ecg_case_signal(mongo_id);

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

CREATE TABLE IF NOT EXISTS tenant_quota (
    tenant_id VARCHAR(64) PRIMARY KEY,
    daily_limit INT NOT NULL DEFAULT 2000,
    used_today INT NOT NULL DEFAULT 0,
    usage_date DATE NOT NULL DEFAULT CURRENT_DATE,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_patient (
    id BIGSERIAL PRIMARY KEY,
    patient_id VARCHAR(80) NOT NULL UNIQUE,
    name VARCHAR(128) NOT NULL,
    age INT,
    gender VARCHAR(8),
    department VARCHAR(64) NOT NULL DEFAULT '心内科',
    admit_date DATE,
    medical_history TEXT,
    current_condition TEXT,
    allergies TEXT,
    remark VARCHAR(512),
    tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    deleted BOOLEAN DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_sys_patient_id ON sys_patient(patient_id);
CREATE INDEX IF NOT EXISTS idx_sys_patient_tenant_id ON sys_patient(tenant_id);
CREATE INDEX IF NOT EXISTS idx_sys_patient_deleted ON sys_patient(deleted);

CREATE TABLE IF NOT EXISTS ecg_diagnosis_record (
    id BIGSERIAL PRIMARY KEY,
    biz_request_id VARCHAR(80) NOT NULL UNIQUE,
    patient_id VARCHAR(80) NOT NULL,
    diagnosis_stage VARCHAR(32) DEFAULT 'AI',
    predicted_class VARCHAR(16),
    predicted_label VARCHAR(128),
    confidence DOUBLE PRECISION,
    risk_level VARCHAR(16),
    rejected BOOLEAN DEFAULT FALSE,
    doctor_comment TEXT,
    recommended_action TEXT,
    doctor_name VARCHAR(64),
    tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    deleted BOOLEAN DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_ecg_diagnosis_request_id ON ecg_diagnosis_record(biz_request_id);
CREATE INDEX IF NOT EXISTS idx_ecg_diagnosis_patient_id ON ecg_diagnosis_record(patient_id);
CREATE INDEX IF NOT EXISTS idx_ecg_diagnosis_tenant_id ON ecg_diagnosis_record(tenant_id);
CREATE INDEX IF NOT EXISTS idx_ecg_diagnosis_deleted ON ecg_diagnosis_record(deleted);

CREATE TABLE IF NOT EXISTS ecg_device_binding (
    id BIGSERIAL PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT',
    device_id VARCHAR(80) NOT NULL,
    patient_id VARCHAR(80) NOT NULL,
    alias VARCHAR(128),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (tenant_id, device_id)
);

CREATE INDEX IF NOT EXISTS idx_device_binding_tenant ON ecg_device_binding(tenant_id);
CREATE INDEX IF NOT EXISTS idx_device_binding_patient ON ecg_device_binding(patient_id);

CREATE TABLE IF NOT EXISTS ecg_follow_up (
    id BIGSERIAL PRIMARY KEY,
    followup_id VARCHAR(80) NOT NULL UNIQUE,
    biz_request_id VARCHAR(80),
    patient_id VARCHAR(80) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT',
    title VARCHAR(255),
    description TEXT,
    scheduled_at TIMESTAMP,
    status VARCHAR(32) NOT NULL DEFAULT 'SCHEDULED',
    completed_at TIMESTAMP,
    cancelled_at TIMESTAMP,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    deleted BOOLEAN DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_follow_up_id ON ecg_follow_up(followup_id);
CREATE INDEX IF NOT EXISTS idx_follow_up_request_id ON ecg_follow_up(biz_request_id);
CREATE INDEX IF NOT EXISTS idx_follow_up_patient_id ON ecg_follow_up(patient_id);
CREATE INDEX IF NOT EXISTS idx_follow_up_tenant_id ON ecg_follow_up(tenant_id);
CREATE INDEX IF NOT EXISTS idx_follow_up_status ON ecg_follow_up(status);

ALTER TABLE ecg_follow_up ADD COLUMN IF NOT EXISTS followup_id VARCHAR(80) NOT NULL UNIQUE;
ALTER TABLE ecg_follow_up ADD COLUMN IF NOT EXISTS title VARCHAR(255);
ALTER TABLE ecg_follow_up ADD COLUMN IF NOT EXISTS description TEXT;
ALTER TABLE ecg_follow_up ADD COLUMN IF NOT EXISTS scheduled_at TIMESTAMP;
ALTER TABLE ecg_follow_up ADD COLUMN IF NOT EXISTS completed_at TIMESTAMP;
ALTER TABLE ecg_follow_up ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMP;

CREATE TABLE IF NOT EXISTS ecg_advice (
    id BIGSERIAL PRIMARY KEY,
    advice_id VARCHAR(80) NOT NULL UNIQUE,
    biz_request_id VARCHAR(80),
    patient_id VARCHAR(80) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT',
    case_id VARCHAR(80),
    advice_type VARCHAR(32) NOT NULL,
    priority VARCHAR(16) NOT NULL DEFAULT 'MEDIUM',
    content TEXT NOT NULL,
    valid_until TIMESTAMP,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    acknowledged_at TIMESTAMP,
    completed_at TIMESTAMP,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    deleted BOOLEAN DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_ecg_advice_id ON ecg_advice(advice_id);
CREATE INDEX IF NOT EXISTS idx_ecg_advice_request_id ON ecg_advice(biz_request_id);
CREATE INDEX IF NOT EXISTS idx_ecg_advice_patient_id ON ecg_advice(patient_id);
CREATE INDEX IF NOT EXISTS idx_ecg_advice_tenant_id ON ecg_advice(tenant_id);
CREATE INDEX IF NOT EXISTS idx_ecg_advice_status ON ecg_advice(status);
CREATE INDEX IF NOT EXISTS idx_ecg_advice_priority ON ecg_advice(priority);

ALTER TABLE ecg_advice ADD COLUMN IF NOT EXISTS advice_id VARCHAR(80) NOT NULL UNIQUE;
ALTER TABLE ecg_advice ADD COLUMN IF NOT EXISTS case_id VARCHAR(80);
ALTER TABLE ecg_advice ADD COLUMN IF NOT EXISTS valid_until TIMESTAMP;
ALTER TABLE ecg_advice ADD COLUMN IF NOT EXISTS status VARCHAR(32) NOT NULL DEFAULT 'PENDING';
ALTER TABLE ecg_advice ADD COLUMN IF NOT EXISTS acknowledged_at TIMESTAMP;
ALTER TABLE ecg_advice ADD COLUMN IF NOT EXISTS completed_at TIMESTAMP;

CREATE TABLE IF NOT EXISTS ecg_feedback (
    id BIGSERIAL PRIMARY KEY,
    feedback_id VARCHAR(80) NOT NULL UNIQUE,
    biz_request_id VARCHAR(80),
    patient_id VARCHAR(80) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT',
    advice_id VARCHAR(80),
    case_id VARCHAR(80),
    status VARCHAR(32) NOT NULL DEFAULT 'SUBMITTED',
    reason TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    deleted BOOLEAN DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_ecg_feedback_id ON ecg_feedback(feedback_id);
CREATE INDEX IF NOT EXISTS idx_ecg_feedback_request_id ON ecg_feedback(biz_request_id);
CREATE INDEX IF NOT EXISTS idx_ecg_feedback_patient_id ON ecg_feedback(patient_id);
CREATE INDEX IF NOT EXISTS idx_ecg_feedback_tenant_id ON ecg_feedback(tenant_id);
CREATE INDEX IF NOT EXISTS idx_ecg_feedback_advice_id ON ecg_feedback(advice_id);

ALTER TABLE ecg_feedback ADD COLUMN IF NOT EXISTS feedback_id VARCHAR(80) NOT NULL UNIQUE;
ALTER TABLE ecg_feedback ADD COLUMN IF NOT EXISTS advice_id VARCHAR(80);
ALTER TABLE ecg_feedback ADD COLUMN IF NOT EXISTS case_id VARCHAR(80);
ALTER TABLE ecg_feedback ADD COLUMN IF NOT EXISTS status VARCHAR(32) NOT NULL DEFAULT 'SUBMITTED';
ALTER TABLE ecg_feedback ADD COLUMN IF NOT EXISTS reason TEXT;
