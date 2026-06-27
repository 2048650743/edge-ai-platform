package com.fhg.business.service;

public interface TenantQuotaService {
    void consumeQuota(String tenantId, int cost);
}
