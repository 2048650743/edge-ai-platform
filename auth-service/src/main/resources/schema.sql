CREATE TABLE IF NOT EXISTS sys_user (
    id BIGSERIAL PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password VARCHAR(128) NOT NULL,
    real_name VARCHAR(64) NOT NULL,
    role VARCHAR(32) NOT NULL DEFAULT 'USER',
    tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT',
    avatar_url VARCHAR(255),
    patient_id VARCHAR(64),
    gender VARCHAR(8),
    age INTEGER,
    phone VARCHAR(32),
    medical_history TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_tenant (
    tenant_id VARCHAR(64) PRIMARY KEY,
    tenant_name VARCHAR(128) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS tenant_id VARCHAR(64) NOT NULL DEFAULT 'DEFAULT';
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS role VARCHAR(32) NOT NULL DEFAULT 'USER';
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS avatar_url VARCHAR(255);
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS patient_id VARCHAR(64);
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS gender VARCHAR(8);
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS age INTEGER;
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS phone VARCHAR(32);
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS medical_history TEXT;

CREATE TABLE IF NOT EXISTS sys_role (
    id BIGSERIAL PRIMARY KEY,
    role_key VARCHAR(64) NOT NULL UNIQUE,
    role_name VARCHAR(64) NOT NULL,
    description VARCHAR(255),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_permission (
    id BIGSERIAL PRIMARY KEY,
    perm_code VARCHAR(128) NOT NULL UNIQUE,
    perm_name VARCHAR(128) NOT NULL,
    description VARCHAR(255),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_role_permission (
    role_id BIGINT NOT NULL,
    permission_id BIGINT NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (role_id, permission_id)
);

CREATE TABLE IF NOT EXISTS sys_user_role (
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, role_id)
);

CREATE INDEX IF NOT EXISTS idx_sys_user_role_user_id ON sys_user_role(user_id);
CREATE INDEX IF NOT EXISTS idx_sys_user_role_role_id ON sys_user_role(role_id);
CREATE INDEX IF NOT EXISTS idx_sys_role_permission_role_id ON sys_role_permission(role_id);
CREATE INDEX IF NOT EXISTS idx_sys_role_permission_permission_id ON sys_role_permission(permission_id);

INSERT INTO sys_tenant (tenant_id, tenant_name, enabled)
VALUES
('GLOBAL', 'Global Platform', TRUE),
('HOSPITAL-001', 'Demo Hospital', TRUE)
ON CONFLICT (tenant_id) DO UPDATE SET
    tenant_name = EXCLUDED.tenant_name,
    enabled = EXCLUDED.enabled;

INSERT INTO sys_role (role_key, role_name, description, enabled)
VALUES
('ADMIN', '系统管理员', '系统运维与权限管理', TRUE),
('DOCTOR', '临床医生', '临床分析与病例管理', TRUE),
('PATIENT', '患者', '患者端用户，查看个人健康数据', TRUE),
('TENANT_ADMIN', 'Tenant Administrator', 'Manage users within a single tenant', TRUE)
ON CONFLICT (role_key) DO UPDATE SET
    role_name = EXCLUDED.role_name,
    description = EXCLUDED.description,
    enabled = EXCLUDED.enabled;

INSERT INTO sys_permission (perm_code, perm_name, description)
VALUES
('AUTH_ROLE_READ', '查看角色', '允许查看角色及权限配置'),
('AUTH_ROLE_MANAGE', '管理角色', '允许创建角色并配置权限'),
('AUTH_USER_READ', '查看用户', '允许查看用户列表'),
('AUTH_USER_ASSIGN_ROLE', '用户角色授权', '允许给用户分配角色'),
('AUTH_USER_MANAGE', '用户管理', '允许创建与维护用户'),
('PROFILE_EDIT', '个人资料修改', '允许修改昵称与头像'),
('PROFILE_PASSWORD_CHANGE', '修改密码', '允许修改自身密码'),
('CASE_REALTIME', '实时诊断', '实时分析与诊断'),
('CASE_HISTORY', '历史病例', '查看历史病例'),
('CASE_ALERTS', '风险告警', '查看风险告警'),
('CASE_TRENDS', '趋势对比', '查看趋势对比'),
('CASE_QUERY', '诊断查询', '允许查询诊断结果'),
('DEVICE_BIND', '设备绑定', '允许绑定采集设备'),
('DEVICE_UNBIND', '设备解绑', '允许解绑采集设备'),
('COLLECTION_START', '发起采集', '允许发起心电数据采集'),
('ADVICE_VIEW', '查看建议', '允许查看医生建议'),
('ADVICE_ACK', '确认建议', '允许确认医生建议'),
('FEEDBACK_SUBMIT', '提交反馈', '允许提交反馈'),
('FOLLOWUP_VIEW', '查看随访', '允许查看随访计划'),
('FOLLOWUP_COMPLETE', '完成随访', '允许标记随访完成')
ON CONFLICT (perm_code) DO UPDATE SET
    perm_name = EXCLUDED.perm_name,
    description = EXCLUDED.description;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.perm_code IN (
    'AUTH_ROLE_READ','AUTH_ROLE_MANAGE','AUTH_USER_READ','AUTH_USER_ASSIGN_ROLE','AUTH_USER_MANAGE',
    'PROFILE_EDIT','PROFILE_PASSWORD_CHANGE','CASE_REALTIME','CASE_HISTORY','CASE_ALERTS','CASE_TRENDS',
    'CASE_QUERY','DEVICE_BIND','DEVICE_UNBIND','COLLECTION_START','ADVICE_VIEW','ADVICE_ACK',
    'FEEDBACK_SUBMIT','FOLLOWUP_VIEW','FOLLOWUP_COMPLETE'
)
WHERE r.role_key = 'ADMIN'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.perm_code IN (
    'PROFILE_EDIT','PROFILE_PASSWORD_CHANGE','CASE_QUERY','CASE_REALTIME','CASE_HISTORY','CASE_ALERTS','CASE_TRENDS',
    'DEVICE_BIND','DEVICE_UNBIND','COLLECTION_START','ADVICE_VIEW','ADVICE_ACK','FEEDBACK_SUBMIT','FOLLOWUP_VIEW','FOLLOWUP_COMPLETE'
)
WHERE r.role_key = 'DOCTOR'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.perm_code IN (
    'PROFILE_EDIT','PROFILE_PASSWORD_CHANGE','CASE_QUERY','CASE_HISTORY',
    'DEVICE_BIND','DEVICE_UNBIND','COLLECTION_START','ADVICE_VIEW','ADVICE_ACK','FEEDBACK_SUBMIT','FOLLOWUP_VIEW','FOLLOWUP_COMPLETE'
)
WHERE r.role_key = 'PATIENT'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.perm_code IN (
    'AUTH_ROLE_READ','AUTH_USER_READ','AUTH_USER_ASSIGN_ROLE','AUTH_USER_MANAGE',
    'PROFILE_EDIT','PROFILE_PASSWORD_CHANGE','CASE_REALTIME','CASE_HISTORY','CASE_ALERTS','CASE_TRENDS'
)
WHERE r.role_key = 'TENANT_ADMIN'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_user (username, password, real_name, role, tenant_id, avatar_url, patient_id, gender, age, phone, medical_history)
VALUES
('admin', '$2a$10$JXltOA1Hu7cOcqJaKEFlr.nwnO5CwUjZ.8SV9YMT0yAJH.SmCMrNi', '系统管理员', 'ADMIN', 'GLOBAL', 'https://api.dicebear.com/7.x/avataaars/svg?seed=admin', NULL, NULL, NULL, NULL, NULL),
('doctor', '$2a$10$JXltOA1Hu7cOcqJaKEFlr.nwnO5CwUjZ.8SV9YMT0yAJH.SmCMrNi', '张医生', 'DOCTOR', 'HOSPITAL-001', 'https://api.dicebear.com/7.x/avataaars/svg?seed=doctor', NULL, '男', 35, '13800000001', NULL),
('patient', '$2a$10$JXltOA1Hu7cOcqJaKEFlr.nwnO5CwUjZ.8SV9YMT0yAJH.SmCMrNi', '测试患者', 'PATIENT', 'HOSPITAL-001', 'https://api.dicebear.com/7.x/avataaars/svg?seed=patient', 'P-HOSP-20240101000001', '男', 58, '13800000002', '高血压病史5年'),
('patient2', '$2a$10$JXltOA1Hu7cOcqJaKEFlr.nwnO5CwUjZ.8SV9YMT0yAJH.SmCMrNi', '李明', 'PATIENT', 'HOSPITAL-001', 'https://api.dicebear.com/7.x/avataaars/svg?seed=patient2', 'P-HOSP-20240101000002', '女', 42, '13800000003', '心律不齐')
ON CONFLICT (username) DO UPDATE SET
    password = EXCLUDED.password,
    tenant_id = EXCLUDED.tenant_id,
    role = EXCLUDED.role,
    patient_id = EXCLUDED.patient_id,
    gender = EXCLUDED.gender,
    age = EXCLUDED.age,
    phone = EXCLUDED.phone,
    medical_history = EXCLUDED.medical_history;

INSERT INTO sys_user_role (user_id, role_id)
SELECT u.id, r.id
FROM sys_user u
JOIN sys_role r ON
    (u.username = 'admin' AND r.role_key = 'ADMIN')
    OR (u.username = 'doctor' AND r.role_key = 'DOCTOR')
    OR (u.username = 'patient' AND r.role_key = 'PATIENT')
    OR (u.username = 'patient2' AND r.role_key = 'PATIENT')
ON CONFLICT (user_id, role_id) DO NOTHING;

CREATE TABLE IF NOT EXISTS sys_api_permission (
    id SERIAL PRIMARY KEY,
    api_path VARCHAR(500) NOT NULL,
    http_method VARCHAR(10) NOT NULL,
    permission_id INTEGER NOT NULL,
    description VARCHAR(255),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(api_path, http_method),
    FOREIGN KEY (permission_id) REFERENCES sys_permission(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_api_permission_path ON sys_api_permission(api_path, http_method);

INSERT INTO sys_api_permission (api_path, http_method, permission_id, description) VALUES
('/api/cases/history', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '获取病历历史'),
('/api/cases/analyses', 'POST', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '新增诊断分析'),
('/api/cases/{requestId}', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '获取诊断结果'),
('/api/cases/{requestId}/signal', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '获取心电信号'),
('/api/cases/{requestId}/explain', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '获取诊断解释'),
('/api/cases/{requestId}/report', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '下载诊断报告'),
('/api/cases/alerts', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '获取告警列表'),
('/api/cases/trends/{patientId}', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '获取患者趋势'),
('/api/cases/clusters', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '获取聚类统计'),
('/api/cases/models/stats', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '获取模型统计'),
('/api/patients/{patientId}', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '获取患者信息'),
('/api/reviews/{requestId}', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '获取医学审查'),
('/api/reviews/{requestId}', 'POST', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '保存医学审查'),
('/api/devices', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'DEVICE_BIND'), '获取设备列表'),
('/api/devices/patients/{patientId}/bindings', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'DEVICE_BIND'), '获取患者设备绑定'),
('/api/devices/{deviceId}', 'DELETE', (SELECT id FROM sys_permission WHERE perm_code = 'DEVICE_UNBIND'), '解绑设备'),
('/api/collections/start', 'POST', (SELECT id FROM sys_permission WHERE perm_code = 'COLLECTION_START'), '发起采集'),
('/api/collections/patient/{patientId}', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'CASE_QUERY'), '获取患者采集记录'),
('/api/advice/patient/{patientId}', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'ADVICE_VIEW'), '获取患者建议'),
('/api/advice/{id}/ack', 'POST', (SELECT id FROM sys_permission WHERE perm_code = 'ADVICE_ACK'), '确认建议'),
('/api/feedback', 'POST', (SELECT id FROM sys_permission WHERE perm_code = 'FEEDBACK_SUBMIT'), '提交反馈'),
('/api/followups/patient/{patientId}', 'GET', (SELECT id FROM sys_permission WHERE perm_code = 'FOLLOWUP_VIEW'), '获取患者随访'),
('/api/followups/{id}/complete', 'POST', (SELECT id FROM sys_permission WHERE perm_code = 'FOLLOWUP_COMPLETE'), '完成随访')
ON CONFLICT (api_path, http_method) DO NOTHING;
