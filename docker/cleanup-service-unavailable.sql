-- 清理 SERVICE_UNAVAILABLE 的降级数据
-- 先查看有多少条需要清理
SELECT COUNT(*) as total_to_delete
FROM ecg_case_result 
WHERE predicted_label = 'SERVICE_UNAVAILABLE' 
   OR predicted_class = 'SERVICE_UNAVAILABLE';

-- 查看具体记录（预览）
SELECT id, biz_request_id, patient_id, predicted_class, predicted_label, status, created_at
FROM ecg_case_result 
WHERE predicted_label = 'SERVICE_UNAVAILABLE' 
   OR predicted_class = 'SERVICE_UNAVAILABLE'
ORDER BY created_at DESC;

-- 执行删除（确认无误后取消注释执行）
-- DELETE FROM ecg_case_result 
-- WHERE predicted_label = 'SERVICE_UNAVAILABLE' 
--    OR predicted_class = 'SERVICE_UNAVAILABLE';

-- 同时清理关联的 signal 数据
-- DELETE FROM ecg_case_signal 
-- WHERE biz_request_id IN (
--     SELECT biz_request_id FROM ecg_case_result 
--     WHERE predicted_label = 'SERVICE_UNAVAILABLE' 
--        OR predicted_class = 'SERVICE_UNAVAILABLE'
-- );

-- 删除后检查
-- SELECT COUNT(*) as remaining FROM ecg_case_result;
