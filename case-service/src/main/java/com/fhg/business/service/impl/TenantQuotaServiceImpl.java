package com.fhg.business.service.impl;

import com.fhg.business.entity.TenantQuotaEntity;
import com.fhg.business.mapper.TenantQuotaMapper;
import com.fhg.business.service.TenantQuotaService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Service
public class TenantQuotaServiceImpl implements TenantQuotaService {

    private final TenantQuotaMapper quotaMapper;

    public TenantQuotaServiceImpl(TenantQuotaMapper quotaMapper) {
        this.quotaMapper = quotaMapper;
    }

    @Override
    public void consumeQuota(String tenantId, int cost) {
        if (tenantId == null || tenantId.isBlank() || "GLOBAL".equalsIgnoreCase(tenantId)) {
            return;
        }
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        // 新租户首次使用时初始化配额行，并发初始化由 tenant_id 唯一键兜底
        if (quotaMapper.selectByTenantId(tenantId) == null) {
            TenantQuotaEntity quota = new TenantQuotaEntity();
            quota.setTenantId(tenantId);
            quota.setDailyLimit(2000);
            quota.setUsedToday(0);
            quota.setUsageDate(today);
            quota.setUpdatedAt(now);
            try {
                quotaMapper.insert(quota);
            } catch (DuplicateKeyException ignored) {
                // 并发初始化冲突，继续走条件更新
            }
        }

        // 条件更新 CAS：额度校验与扣减合并为单条原子 UPDATE（含跨天重置），
        // 影响行数为 0 即当日额度不足，并发请求串行竞争行锁，不存在超扣窗口
        int updated = quotaMapper.tryConsumeQuota(tenantId, cost, today, now);
        if (updated == 0) {
            throw new IllegalStateException("租户配额不足，请联系管理员扩容");
        }
    }
}
