package com.fhg.business.service.impl;

import com.fhg.business.entity.TenantQuotaEntity;
import com.fhg.business.mapper.TenantQuotaMapper;
import com.fhg.business.service.TenantQuotaService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    @Transactional
    public void consumeQuota(String tenantId, int cost) {
        if (tenantId == null || tenantId.isBlank() || "GLOBAL".equalsIgnoreCase(tenantId)) {
            return;
        }
        for (int i = 0; i < 3; i++) {
            TenantQuotaEntity quota = quotaMapper.selectByTenantId(tenantId);
            if (quota == null) {
                quota = new TenantQuotaEntity();
                quota.setTenantId(tenantId);
                quota.setDailyLimit(2000);
                quota.setUsedToday(0);
                quota.setUsageDate(LocalDate.now(ZoneOffset.UTC));
                quota.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
                quotaMapper.insert(quota);
            }
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            if (!today.equals(quota.getUsageDate())) {
                quota.setUsageDate(today);
                quota.setUsedToday(0);
            }
            int used = quota.getUsedToday() == null ? 0 : quota.getUsedToday();
            int limit = quota.getDailyLimit() == null ? 2000 : quota.getDailyLimit();
            if (used + cost > limit) {
                throw new IllegalStateException("租户配额不足，请联系管理员扩容");
            }
            quota.setUsedToday(used + cost);
            quota.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
            int updated = quotaMapper.updateById(quota);
            if (updated > 0) {
                return;
            }
        }
        throw new IllegalStateException("租户配额更新失败，请稍后重试");
    }
}
