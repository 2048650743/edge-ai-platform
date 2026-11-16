-- ============================================================
-- 演示数据（幂等，可重复执行）
-- 内容：3 位演示患者 + 最近 12 天病例结果（3 人 × 12 天 = 36 条，N/S/V/F/Q 混合分布）
-- 覆盖页面：病例历史、Dashboard 趋势/告警/风险统计/聚类（doctor 账号，HOSPITAL-001 租户）
-- 说明：波形明细（ecg_case_signal / Mongo）由真实诊断产生，不在 seed 范围
-- 执行：docker exec -i fhg-postgres psql -U fhg -d fhgnet_case -v ON_ERROR_STOP=1 < docker/seed-demo.sql
--       或：powershell -File scripts/seed-demo.ps1
-- ============================================================

BEGIN;

-- ---------- 患者档案（HOSPITAL-001 租户）----------
INSERT INTO sys_patient
    (patient_id, name, age, gender, department, admit_date, medical_history, current_condition, allergies, remark, tenant_id)
VALUES
    ('PT-DEMO-001', '张伟', 58, '男', '心内科', CURRENT_DATE - 30,
     '高血压 8 年，冠心病史 3 年', '病情稳定，偶发胸闷', '青霉素过敏', '演示数据：每日监护', 'HOSPITAL-001'),
    ('PT-DEMO-002', '王芳', 46, '女', '心内科', CURRENT_DATE - 21,
     '窦性心律不齐 2 年', '偶有心悸，夜间明显', '无已知过敏', '演示数据：每日监护', 'HOSPITAL-001'),
    ('PT-DEMO-003', '李强', 67, '男', '心内科', CURRENT_DATE - 14,
     '陈旧性心肌梗死 5 年，PCI 术后', '活动后气促，需随访', '磺胺类过敏', '演示数据：每日监护', 'HOSPITAL-001')
ON CONFLICT (patient_id) DO NOTHING;

-- ---------- 病例结果 ----------
WITH classes(cls, label, risk) AS (
    VALUES
        ('N', 'Normal Sinus Rhythm',      'LOW'),
        ('S', 'Supraventricular Ectopic', 'MEDIUM'),
        ('V', 'Ventricular Ectopic',      'HIGH'),
        ('F', 'Fusion Beat',              'MEDIUM'),
        ('Q', 'Unclassified',             'LOW')
),
seq(day, pid, idx, tenant, cls) AS (
    SELECT d.day, p.pid, p.idx, p.tenant,
           (ARRAY['N','N','N','N','N','S','V','F','Q','N'])
               [1 + ((d.day * 3 + p.idx * 5) % 10)]
    FROM generate_series(0, 11) AS d(day)
    CROSS JOIN (VALUES
        ('PT-DEMO-001', 0, 'HOSPITAL-001'),
        ('PT-DEMO-002', 1, 'HOSPITAL-001'),
        ('PT-DEMO-003', 2, 'HOSPITAL-001')
    ) AS p(pid, idx, tenant)
)
INSERT INTO ecg_case_result
    (biz_request_id, patient_id, device_id, tenant_id, sampling_rate, lead_names, signal_hash,
     predicted_class, predicted_label, confidence, rejected, risk_level, latency_ms, model_version,
     source_type, status, version, created_at, updated_at)
SELECT
    'demo-' || s.pid || '-' || s.day,
    s.pid,
    'DEV-ECG-' || (1 + (s.day + s.idx) % 3),
    s.tenant,
    360,
    'MLII',
    md5('demo-' || s.pid || '-' || s.day),
    c.cls,
    c.label,
    0.83 + ((s.day * 7 + s.idx * 13) % 17)::numeric / 100,
    false,
    c.risk,
    120 + (s.day * 3 + s.idx * 5) % 200,
    'cnn-lstm-v2.1',
    'DEMO-SEED',
    'DONE',
    0,
    now() - (s.day || ' days')::interval - (s.idx * 2 || ' hours')::interval,
    now() - (s.day || ' days')::interval - (s.idx * 2 || ' hours')::interval
FROM seq s
JOIN classes c ON c.cls = s.cls
ON CONFLICT (biz_request_id) DO NOTHING;

COMMIT;
