package com.fhg.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.fhg.business.dto.AnalyzeRequest;
import com.fhg.business.dto.AnalyzeResponse;
import com.fhg.business.dto.AnalyzeTaskMessage;
import com.fhg.business.dto.AnalyzeTaskResponse;
import com.fhg.business.dto.CaseResultResponse;
import com.fhg.business.dto.ClusterStat;
import com.fhg.business.dto.DiagnosisRecordDTO;
import com.fhg.business.dto.RiskStat;
import com.fhg.business.dto.TrendPoint;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import com.fhg.business.entity.EcgCaseResultEntity;
import com.fhg.business.mapper.EcgCaseResultMapper;
import com.fhg.business.security.TenantContext;
import com.fhg.business.service.AiInferenceService;
import com.fhg.business.service.CaseResultService;
import com.fhg.business.service.CaseSignalService;
import com.fhg.business.service.DiagnosisRecordService;
import com.fhg.business.service.PatientService;
import com.fhg.business.service.TenantQuotaService;
import com.fhg.business.util.DiagnosisLabelUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.UUID;

@Service
public class CaseResultServiceImpl implements CaseResultService {
    private static final Logger logger = LoggerFactory.getLogger(CaseResultServiceImpl.class);
    private static final String DEFAULT_SOURCE = "WEB_UPLOAD";
    private static final String REQUIRED_FORMAT = "mortis_ecg_v1:[L,2],rpeak-patch-compatible";

    private static final String RESULT_CACHE_PREFIX = "ecg:result:";
    private static final String LOCK_PREFIX = "ecg:lock:";
    private static final String NULL_CACHE_MARKER = "__NULL__";
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class
    );

    private final EcgCaseResultMapper caseResultMapper;
    private final AiInferenceService aiInferenceService;
    private final DiagnosisRecordService diagnosisRecordService;
    private final RabbitTemplate rabbitTemplate;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final TaskExecutor analyzeTaskExecutor;
    private final Cache<String, AnalyzeResponse> localAnalyzeCache;
    private final TenantQuotaService tenantQuotaService;
    private final CaseSignalService caseSignalService;
    private final PatientService patientService;
    private final RBloomFilter<String> requestIdBloomFilter;
    private final RedissonClient redissonClient;
    private final long redisTtlSeconds;
    private final long redisNullTtlSeconds;
    private final long redisTtlJitterSeconds;
    private final long lockSeconds;
    private final long lockWaitMs;
    private final int maxWaitRetries;

    public CaseResultServiceImpl(
            EcgCaseResultMapper caseResultMapper,
            AiInferenceService aiInferenceService,
            DiagnosisRecordService diagnosisRecordService,
            RabbitTemplate rabbitTemplate,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            @Qualifier("analyzeTaskExecutor") TaskExecutor analyzeTaskExecutor,
            Cache<String, AnalyzeResponse> localAnalyzeCache,
            TenantQuotaService tenantQuotaService,
            CaseSignalService caseSignalService,
            PatientService patientService,
            RBloomFilter<String> requestIdBloomFilter,
            RedissonClient redissonClient,
            @Value("${app.cache.redis.ttl-seconds:300}") long redisTtlSeconds,
            @Value("${app.cache.redis.null-ttl-seconds:45}") long redisNullTtlSeconds,
            @Value("${app.cache.redis.jitter-seconds:120}") long redisTtlJitterSeconds,
            @Value("${app.cache.redis.lock-seconds:8}") long lockSeconds,
            @Value("${app.cache.redis.wait-ms:80}") long lockWaitMs,
            @Value("${app.cache.redis.max-wait-retries:25}") int maxWaitRetries
    ) {
        this.caseResultMapper = caseResultMapper;
        this.aiInferenceService = aiInferenceService;
        this.diagnosisRecordService = diagnosisRecordService;
        this.rabbitTemplate = rabbitTemplate;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.analyzeTaskExecutor = analyzeTaskExecutor;
        this.localAnalyzeCache = localAnalyzeCache;
        this.tenantQuotaService = tenantQuotaService;
        this.caseSignalService = caseSignalService;
        this.patientService = patientService;
        this.requestIdBloomFilter = requestIdBloomFilter;
        this.redissonClient = redissonClient;
        this.redisTtlSeconds = redisTtlSeconds;
        this.redisNullTtlSeconds = redisNullTtlSeconds;
        this.redisTtlJitterSeconds = redisTtlJitterSeconds;
        this.lockSeconds = lockSeconds;
        this.lockWaitMs = lockWaitMs;
        this.maxWaitRetries = maxWaitRetries;
    }

    @Override
    public AnalyzeTaskResponse submitAsync(AnalyzeRequest request) {
        validateAnalyzeRequest(request);
        logger.info("Async analyze request received: requestId={}, patientId={}", request.requestId(), request.patientId());
        String tenantId = resolveTenantId();
        AnalyzeRequest enriched = enrichTenantMetadata(request, tenantId);
        List<String> leadNamesForSave = enriched.leadNames() != null && !enriched.leadNames().isEmpty() 
            ? enriched.leadNames() 
            : enriched.getLeadNamesOrDefault();
        caseSignalService.saveSignal(enriched.requestId(), tenantId, enriched.samplingRate(), leadNamesForSave, enriched.signal());
        tenantQuotaService.consumeQuota(tenantId, 1);
        upsertQueuedRecord(enriched);
        
        int maxRetries = 3;
        Exception lastException = null;
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                rabbitTemplate.convertAndSend("ecg.analyze.exchange", "ecg.analyze.routing.key", new AnalyzeTaskMessage(enriched));
                logger.info("Message sent to RabbitMQ successfully: requestId={}", enriched.requestId());
                return new AnalyzeTaskResponse(enriched.requestId(), "QUEUED");
            } catch (Exception e) {
                lastException = e;
                logger.warn("RabbitMQ message send failed (attempt {}/{}): requestId={}, error={}", 
                        attempt, maxRetries, enriched.requestId(), e.getMessage());
                if (attempt < maxRetries) {
                    try {
                        Thread.sleep(100L * attempt);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
        
        logger.error("RabbitMQ message send failed after {} retries: requestId={}", maxRetries, enriched.requestId(), lastException);
        upsertFailureRecord(enriched, "RabbitMQ submit failed after " + maxRetries + " retries: " + lastException.getMessage(), signalHash(request));
        throw new RuntimeException("Failed to submit async task to message queue after " + maxRetries + " attempts", lastException);
    }

    @Override
    public CompletableFuture<AnalyzeResponse> analyzeSync(AnalyzeRequest request) {
        return doAnalyzeSync(request, true);
    }

    /**
     * @param chargeQuota HTTP 同步路径传 true（进入分析链路时扣配额）；
     *                    MQ 异步回放路径传 false（submitAsync 受理时已扣，避免重复扣费）
     */
    private CompletableFuture<AnalyzeResponse> doAnalyzeSync(AnalyzeRequest request, boolean chargeQuota) {
        validateAnalyzeRequest(request);
        logger.info("Sync analyze request received: requestId={}, patientId={}", request.requestId(), request.patientId());
        String tenantId = resolveTenantId();
        AnalyzeRequest enriched = enrichTenantMetadata(request, tenantId);

        if (requestIdBloomFilter.contains(enriched.requestId())) {
            String cacheKey = RESULT_CACHE_PREFIX + tenantId + ":" + signalHash(enriched);
            AnalyzeResponse cached = readFromMultiLevelCache(cacheKey);
            if (cached != null) {
                logger.info("Bloom filter hit + cache hit for duplicate requestId: {}", enriched.requestId());
                upsertSuccessRecord(enriched, cached, signalHash(enriched));
                return CompletableFuture.completedFuture(cached);
            }
        }

        List<String> leadNamesForSave = enriched.leadNames() != null && !enriched.leadNames().isEmpty()
            ? enriched.leadNames()
            : enriched.getLeadNamesOrDefault();
        caseSignalService.saveSignal(enriched.requestId(), tenantId, enriched.samplingRate(), leadNamesForSave, enriched.signal());
        if (chargeQuota) {
            tenantQuotaService.consumeQuota(tenantId, 1);
        }
        String signalHash = signalHash(request);
        return CompletableFuture.supplyAsync(() -> {
                    TenantContext.setTenantId(tenantId);
                    try {
                        return analyzeWithCacheAndLock(enriched, signalHash, tenantId);
                    } finally {
                        TenantContext.clear();
                    }
                }, analyzeTaskExecutor)
                .exceptionally(ex -> {
                    upsertFailureRecord(enriched, ex.getMessage(), signalHash);
                    throw new RuntimeException(ex);
                });
    }

    private AnalyzeResponse analyzeWithCacheAndLock(AnalyzeRequest request, String signalHash, String tenantId) {
        String cacheKey = RESULT_CACHE_PREFIX + tenantId + ":" + signalHash;
        AnalyzeResponse cached = readFromMultiLevelCache(cacheKey);
        if (cached != null) {
            upsertSuccessRecord(request, cached, signalHash);
            return cached;
        }

        String lockKey = LOCK_PREFIX + tenantId + ":" + signalHash;
        RLock distributedLock = redissonClient.getLock(lockKey);

        boolean lockAcquired = false;
        try {
            // watchdog 续期模式：租期默认 30s 且持有期间自动续期，推理长耗时（Feign readTimeout 30s 兜底）
            // 不会出现"锁过期 + 第二线程重复调推理"的防击穿窗口；finally 中 isHeldByCurrentThread 判定后解锁
            lockAcquired = distributedLock.tryLock(lockSeconds, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.warn("Redisson lock acquisition interrupted for signalHash: {}", signalHash);
        }

        if (!lockAcquired) {
            logger.info("Redisson lock not acquired, waiting for cache warm-up: signalHash={}", signalHash);
            AnalyzeResponse waitedCached = waitForWarmCache(cacheKey);
            if (waitedCached != null) {
                upsertSuccessRecord(request, waitedCached, signalHash);
                return waitedCached;
            }
            AnalyzeResponse fallbackCached = readFromMultiLevelCache(cacheKey);
            if (fallbackCached != null) {
                upsertSuccessRecord(request, fallbackCached, signalHash);
                return fallbackCached;
            }
            throw new RuntimeException("Failed to acquire lock and no cache available for requestId: " + request.requestId());
        }

        try {
            AnalyzeResponse lockedCache = readFromMultiLevelCache(cacheKey);
            if (lockedCache != null) {
                upsertSuccessRecord(request, lockedCache, signalHash);
                return lockedCache;
            }
            AnalyzeResponse response = aiInferenceService.analyze(request);
            if (response == null) {
                writeNullCache(cacheKey);
                throw new IllegalStateException("Model inference returned empty result");
            }
            writeToMultiLevelCache(cacheKey, response);
            requestIdBloomFilter.add(request.requestId());
            upsertSuccessRecord(request, response, signalHash);
            return response;
        } finally {
            if (distributedLock.isHeldByCurrentThread()) {
                distributedLock.unlock();
            }
        }
    }

    private AnalyzeResponse waitForWarmCache(String cacheKey) {
        for (int i = 0; i < maxWaitRetries; i++) {
            AnalyzeResponse cached = readFromMultiLevelCache(cacheKey);
            if (cached != null) {
                logger.debug("Cache hit after wait: cacheKey={}, attempt={}", cacheKey, i + 1);
                return cached;
            }
            try {
                Thread.sleep(lockWaitMs);
            } catch (InterruptedException ex) {
                logger.warn("waitForWarmCache interrupted at attempt={}: {}", i + 1, ex.getMessage());
                Thread.currentThread().interrupt();
                throw new RuntimeException("Cache wait interrupted", ex);
            }
        }
        logger.warn("Cache wait timeout after {} retries for key: {}", maxWaitRetries, cacheKey);
        return null;
    }

    private AnalyzeResponse readFromMultiLevelCache(String cacheKey) {
        AnalyzeResponse localHit = localAnalyzeCache.getIfPresent(cacheKey);
        if (localHit != null) {
            return localHit;
        }
        String redisHit = redisTemplate.opsForValue().get(cacheKey);
        if (redisHit == null || redisHit.isBlank()) {
            return null;
        }
        if (NULL_CACHE_MARKER.equals(redisHit)) {
            return null;
        }
        try {
            AnalyzeResponse response = objectMapper.readValue(redisHit, AnalyzeResponse.class);
            localAnalyzeCache.put(cacheKey, response);
            return response;
        } catch (JsonProcessingException ex) {
            redisTemplate.delete(cacheKey);
            return null;
        }
    }

    private void writeToMultiLevelCache(String cacheKey, AnalyzeResponse response) {
        localAnalyzeCache.put(cacheKey, response);
        long ttl = redisTtlSeconds + randomJitter(redisTtlJitterSeconds);
        try {
            String payload = objectMapper.writeValueAsString(response);
            redisTemplate.opsForValue().set(cacheKey, payload, Duration.ofSeconds(ttl));
        } catch (JsonProcessingException ignored) {
        }
    }

    private void writeNullCache(String cacheKey) {
        // 直接使用配置的空值缓存 TTL（防穿透），配置与代码行为一致
        redisTemplate.opsForValue().set(cacheKey, NULL_CACHE_MARKER, Duration.ofSeconds(redisNullTtlSeconds));
        logger.debug("Null cache written: cacheKey={}, ttl={}s", cacheKey, redisNullTtlSeconds);
    }

    private <T> T executeWithOptimisticLockRetry(java.util.function.Supplier<T> operation, int maxRetries, String operationName) {
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                return operation.get();
            } catch (org.springframework.dao.OptimisticLockingFailureException e) {
                logger.warn("Optimistic lock conflict on {} (attempt {}/{}): {}", operationName, attempt, maxRetries, e.getMessage());
                if (attempt >= maxRetries) {
                    throw e;
                }
                try {
                    Thread.sleep(50L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException("Interrupted during optimistic lock retry", ie);
                }
            }
        }
        throw new IllegalStateException("Should not reach here");
    }

    private long randomJitter(long maxJitter) {
        if (maxJitter <= 0) {
            return 0;
        }
        return ThreadLocalRandom.current().nextLong(maxJitter + 1);
    }

    private boolean tryAcquireDistributedLock(String lockKey, String token) {
        Boolean success = redisTemplate.opsForValue().setIfAbsent(lockKey, token, Duration.ofSeconds(lockSeconds));
        return Boolean.TRUE.equals(success);
    }

    @Override
    public void consumeAsyncTask(AnalyzeTaskMessage message) {
        AnalyzeRequest request = message.request();
        if (request == null) {
            return;
        }
        String tenantId = request.metadata() == null ? null : request.metadata().get("tenantId");
        if (tenantId != null && !tenantId.isBlank()) {
            TenantContext.setTenantId(tenantId);
        }
        try {
            // MQ 回放路径：submitAsync 受理时已扣配额，此处不再扣费
            doAnalyzeSync(request, false).join();
        } finally {
            TenantContext.clear();
        }
    }

    @Override
    public Optional<CaseResultResponse> findByRequestId(String requestId) {
        String tenantId = resolveTenantId();
        EcgCaseResultEntity entity = isGlobalTenant(tenantId)
                ? caseResultMapper.selectByRequestId(requestId)
                : caseResultMapper.selectByRequestIdAndTenant(requestId, tenantId);
        if (entity == null) {
            return Optional.empty();
        }
        return Optional.of(mapToResponse(entity));
    }

    @Override
    public List<CaseResultResponse> getHistory(int limit, int offset) {
        LambdaQueryWrapper<EcgCaseResultEntity> queryWrapper = new LambdaQueryWrapper<>();
        String tenantId = resolveTenantId();
        if (!isGlobalTenant(tenantId)) {
            queryWrapper.eq(EcgCaseResultEntity::getTenantId, tenantId);
        }
        queryWrapper.orderByDesc(EcgCaseResultEntity::getCreatedAt);
        queryWrapper.last("LIMIT " + limit + " OFFSET " + offset);
        List<EcgCaseResultEntity> entities = caseResultMapper.selectList(queryWrapper);
        logger.info("getHistory retrieved {} records, limit={}, offset={}", entities.size(), limit, offset);
        return entities.stream().map(this::mapToResponse).toList();
    }

    @Override
    public List<CaseResultResponse> getHistoryWithFilters(
            int limit, int offset,
            String patientId,
            String deviceId,
            String predictedClass,
            String riskLevel) {
        LambdaQueryWrapper<EcgCaseResultEntity> queryWrapper = new LambdaQueryWrapper<>();
        String tenantId = resolveTenantId();

        // 租户隔离始终生效：即使请求带了 patientId，也不能跨租户读取
        if (!isGlobalTenant(tenantId)) {
            queryWrapper.in(EcgCaseResultEntity::getTenantId, tenantId, "GLOBAL");
        }
        if (patientId != null && !patientId.isBlank()) {
            queryWrapper.eq(EcgCaseResultEntity::getPatientId, patientId);
        }
        
        if (deviceId != null && !deviceId.isBlank()) {
            queryWrapper.eq(EcgCaseResultEntity::getDeviceId, deviceId);
        }
        if (predictedClass != null && !predictedClass.isBlank() && !"ALL".equals(predictedClass)) {
            queryWrapper.eq(EcgCaseResultEntity::getPredictedClass, predictedClass);
        }
        if (riskLevel != null && !riskLevel.isBlank() && !"ALL".equals(riskLevel)) {
            queryWrapper.eq(EcgCaseResultEntity::getRiskLevel, riskLevel);
        }
        queryWrapper.eq(EcgCaseResultEntity::getStatus, "DONE");
        queryWrapper.orderByDesc(EcgCaseResultEntity::getCreatedAt);
        queryWrapper.last("LIMIT " + limit + " OFFSET " + offset);
        List<EcgCaseResultEntity> entities = caseResultMapper.selectList(queryWrapper);
        logger.info("getHistoryWithFilters retrieved {} records, limit={}, offset={}, patientId={}, deviceId={}, predictedClass={}, riskLevel={}, tenantId={}",
                entities.size(), limit, offset, patientId, deviceId, predictedClass, riskLevel, tenantId);
        return entities.stream().map(this::mapToResponse).toList();
    }

    @Override
    public List<CaseResultResponse> getHistory() {
        return getHistory(100, 0);
    }

    private CaseResultResponse mapToResponse(EcgCaseResultEntity entity) {
        String patientName = null;
        if (entity.getPatientId() != null) {
            patientName = patientService.getPatientName(entity.getPatientId());
        }
        return new CaseResultResponse(
                entity.getRequestId(),
                entity.getPatientId(),
                patientName,
                entity.getDeviceId(),
                entity.getSourceType(),
                entity.getCreatedBy(),
                entity.getStatus(),
                entity.getPredictedClass(),
                entity.getPredictedLabel(),
                entity.getConfidence(),
                entity.getRejected(),
                entity.getRiskLevel(),
                entity.getFinalClass(),
                entity.getFinalLabel(),
                entity.getFinalRiskLevel(),
                entity.getDoctorComment(),
                entity.getLatencyMs(),
                entity.getModelVersion(),
                entity.getErrorMessage(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    @Override
    public List<EcgCaseResultEntity> getRiskAlerts(int limit) {
        int safeLimit = clampLimit(limit, 12, 200);
        LambdaQueryWrapper<EcgCaseResultEntity> queryWrapper = new LambdaQueryWrapper<>();
        String tenantId = resolveTenantId();
        if (!isGlobalTenant(tenantId)) {
            queryWrapper.eq(EcgCaseResultEntity::getTenantId, tenantId);
        }
        queryWrapper.eq(EcgCaseResultEntity::getStatus, "DONE");
        queryWrapper.orderByDesc(EcgCaseResultEntity::getCreatedAt);
        queryWrapper.last("LIMIT " + safeLimit);
        return caseResultMapper.selectList(queryWrapper);
    }

    private void validateAnalyzeRequest(AnalyzeRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("AnalyzeRequest cannot be null");
        }
        if (request.requestId() == null || request.requestId().isBlank()) {
            throw new IllegalArgumentException("requestId is required");
        }
        if (request.signal() == null || request.signal().isEmpty()) {
            throw new IllegalArgumentException("signal data is required");
        }
        if (request.samplingRate() <= 0 || request.samplingRate() > 10000) {
            throw new IllegalArgumentException("samplingRate must be between 1 and 10000 Hz");
        }
    }

    private String resolveTenantId() {
        String tenantId = TenantContext.getTenantId();
        return tenantId == null || tenantId.isBlank() ? "DEFAULT" : tenantId;
    }

    private boolean isGlobalTenant(String tenantId) {
        return "GLOBAL".equalsIgnoreCase(tenantId);
    }

    private AnalyzeRequest enrichTenantMetadata(AnalyzeRequest request, String tenantId) {
        java.util.Map<String, String> metadata = request.metadata() != null 
                ? new java.util.HashMap<>(request.metadata()) 
                : new java.util.HashMap<>();
        metadata.putIfAbsent("tenantId", tenantId);
        metadata.putIfAbsent("source", DEFAULT_SOURCE);
        metadata.putIfAbsent("format", REQUIRED_FORMAT);
        return new AnalyzeRequest(
                request.requestId(),
                request.patientId(),
                request.samplingRate(),
                request.leadNames(),
                request.signal(),
                metadata
        );
    }

    private int clampLimit(int limit, int min, int max) {
        if (limit <= 0) return min;
        return Math.min(limit, max);
    }

    @Transactional
    protected void upsertQueuedRecord(AnalyzeRequest request) {
        String tenantId = resolveTenantId();
        EcgCaseResultEntity existed = isGlobalTenant(tenantId)
                ? caseResultMapper.selectByRequestId(request.requestId())
                : caseResultMapper.selectByRequestIdAndTenant(request.requestId(), tenantId);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        EcgCaseResultEntity entity = existed == null ? new EcgCaseResultEntity() : existed;
        entity.setRequestId(request.requestId());
        entity.setTenantId(tenantId);
        entity.setPatientId(request.patientId());
        entity.setDeviceId(extractDeviceId(request));
        entity.setSourceType(extractSourceType(request));
        entity.setCreatedBy(extractCreatedBy(request));
        entity.setStatus("QUEUED");
        entity.setSamplingRate(request.samplingRate());
        entity.setLeadNames(request.leadNames() != null ? String.join(",", request.leadNames()) : "ECG1,ECG2");
        // signal_hash 为 NOT NULL 列（幂等/缓存键），受理阶段即写入，避免异步录取 INSERT 违约
        entity.setSignalHash(signalHash(request));
        entity.setCreatedAt(entity.getCreatedAt() == null ? now : entity.getCreatedAt());
        entity.setUpdatedAt(now);
        try {
            if (entity.getId() == null) {
                caseResultMapper.insert(entity);
            } else {
                caseResultMapper.updateById(entity);
            }
        } catch (DuplicateKeyException e) {
            logger.warn("Duplicate key on insert, updating existing record: requestId={}", request.requestId());
            EcgCaseResultEntity existing = caseResultMapper.selectByRequestId(request.requestId());
            if (existing != null) {
                existing.setStatus("QUEUED");
                existing.setUpdatedAt(now);
                caseResultMapper.updateById(existing);
            }
        }
    }

    @Transactional
    protected void upsertSuccessRecord(AnalyzeRequest request, AnalyzeResponse response, String signalHash) {
        String tenantId = resolveTenantId();
        EcgCaseResultEntity existed = isGlobalTenant(tenantId)
                ? caseResultMapper.selectByRequestId(request.requestId())
                : caseResultMapper.selectByRequestIdAndTenant(request.requestId(), tenantId);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        EcgCaseResultEntity entity = existed == null ? new EcgCaseResultEntity() : existed;
        entity.setRequestId(request.requestId());
        entity.setTenantId(tenantId);
        entity.setPatientId(request.patientId());
        entity.setDeviceId(extractDeviceId(request));
        entity.setSourceType(extractSourceType(request));
        entity.setCreatedBy(extractCreatedBy(request));
        entity.setStatus("DONE");
        entity.setSamplingRate(request.samplingRate());
        entity.setLeadNames(request.leadNames() != null ? String.join(",", request.leadNames()) : "ECG1,ECG2");
        entity.setPredictedClass(response.predictedClass());
        entity.setPredictedLabel(response.predictedLabel());
        entity.setConfidence(response.confidence());
        entity.setRiskLevel(response.riskLevel());
        entity.setModelVersion(response.modelVersion());
        entity.setLatencyMs(response.latencyMs());
        entity.setSignalHash(signalHash);
        entity.setUpdatedAt(now);
        if (entity.getCreatedAt() == null) {
            entity.setCreatedAt(now);
        }
        try {
            if (entity.getId() == null) {
                caseResultMapper.insert(entity);
            } else {
                executeWithOptimisticLockRetry(() -> {
                    EcgCaseResultEntity fresh = caseResultMapper.selectById(entity.getId());
                    if (fresh != null) {
                        entity.setVersion(fresh.getVersion());
                    }
                    int rows = caseResultMapper.updateById(entity);
                    // MyBatis-Plus 乐观锁拦截器在影响行数为 0 时不抛异常，必须显式翻译为重试信号
                    if (rows <= 0) {
                        throw new org.springframework.dao.OptimisticLockingFailureException(
                                "0 rows updated (version conflict): requestId=" + request.requestId());
                    }
                    return rows;
                }, 3, "upsertSuccessRecord:" + request.requestId());
            }
        } catch (DuplicateKeyException e) {
            logger.warn("Duplicate key on success insert, updating: requestId={}", request.requestId());
        }
        
        DiagnosisRecordDTO aiDiagnosis = new DiagnosisRecordDTO();
        aiDiagnosis.setRequestId(request.requestId());
        aiDiagnosis.setPatientId(request.patientId());
        aiDiagnosis.setDiagnosisStage("AI");
        aiDiagnosis.setPredictedClass(response.predictedClass());
        aiDiagnosis.setPredictedLabel(response.predictedLabel());
        aiDiagnosis.setConfidence(response.confidence());
        aiDiagnosis.setRiskLevel(response.riskLevel());
        aiDiagnosis.setRejected(false);
        diagnosisRecordService.createDiagnosisRecord(aiDiagnosis);
        logger.info("Created AI diagnosis record for requestId: {}", request.requestId());
    }

    @Transactional
    protected void upsertFailureRecord(AnalyzeRequest request, String errorMessage, String signalHash) {
        String tenantId = resolveTenantId();
        EcgCaseResultEntity existed = isGlobalTenant(tenantId)
                ? caseResultMapper.selectByRequestId(request.requestId())
                : caseResultMapper.selectByRequestIdAndTenant(request.requestId(), tenantId);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        EcgCaseResultEntity entity = existed == null ? new EcgCaseResultEntity() : existed;
        entity.setRequestId(request.requestId());
        entity.setTenantId(tenantId);
        entity.setPatientId(request.patientId());
        entity.setDeviceId(extractDeviceId(request));
        entity.setSourceType(extractSourceType(request));
        entity.setCreatedBy(extractCreatedBy(request));
        entity.setStatus("FAILED");
        entity.setSamplingRate(request.samplingRate());
        entity.setLeadNames(request.leadNames() != null ? String.join(",", request.leadNames()) : "ECG1,ECG2");
        entity.setErrorMessage(errorMessage);
        entity.setSignalHash(signalHash);
        entity.setUpdatedAt(now);
        if (entity.getCreatedAt() == null) {
            entity.setCreatedAt(now);
        }
        try {
            if (entity.getId() == null) {
                caseResultMapper.insert(entity);
            } else {
                caseResultMapper.updateById(entity);
            }
        } catch (DuplicateKeyException e) {
            logger.warn("Duplicate key on failure insert, updating: requestId={}", request.requestId());
        }
    }

    @Override
    public List<TrendPoint> getPatientTrend(String patientId, int limit) {
        int safeLimit = clampLimit(limit, 12, 200);
        LambdaQueryWrapper<EcgCaseResultEntity> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(EcgCaseResultEntity::getPatientId, patientId);
        // 租户过滤：普通租户可见自己 + GLOBAL 共享数据，与其他读路径保持一致
        String trendTenantId = resolveTenantId();
        if (!isGlobalTenant(trendTenantId)) {
            queryWrapper.in(EcgCaseResultEntity::getTenantId, trendTenantId, "GLOBAL");
        }
        queryWrapper.eq(EcgCaseResultEntity::getStatus, "DONE");
        queryWrapper.orderByDesc(EcgCaseResultEntity::getCreatedAt);
        queryWrapper.last("LIMIT " + safeLimit);
        List<EcgCaseResultEntity> entities = caseResultMapper.selectList(queryWrapper);
        logger.info("getPatientTrend retrieved {} records for patientId: {}", entities.size(), patientId);
        return entities.stream()
                .map(e -> new TrendPoint(
                        e.getRequestId(),
                        e.getPatientId(),
                        e.getRiskLevel(),
                        calculateRiskScore(e.getFinalRiskLevel() != null && !e.getFinalRiskLevel().isBlank() ? e.getFinalRiskLevel() : e.getRiskLevel()),
                        e.getConfidence(),
                        e.getPredictedLabel(),
                        e.getPredictedClass(),
                        e.getFinalClass(),
                        e.getFinalLabel(),
                        e.getFinalRiskLevel(),
                        e.getModelVersion(),
                        e.getCreatedAt()
                ))
                .toList();
    }

    private int calculateRiskScore(String riskLevel) {
        if (riskLevel == null) return 0;
        return switch (riskLevel.toUpperCase()) {
            case "HIGH" -> 80;
            case "MEDIUM" -> 50;
            case "LOW" -> 20;
            default -> 0;
        };
    }

    @Override
    public List<ClusterStat> getClusterStats(int limit) {
        int safeLimit = clampLimit(limit, 12, 500);
        LambdaQueryWrapper<EcgCaseResultEntity> queryWrapper = new LambdaQueryWrapper<>();
        String tenantId = resolveTenantId();
        if (isGlobalTenant(tenantId)) {
            // GLOBAL 租户（admin）可以看到所有数据
        } else {
            // 普通租户可以看到自己租户的数据 + GLOBAL 租户的数据
            queryWrapper.in(EcgCaseResultEntity::getTenantId, tenantId, "GLOBAL");
        }
        queryWrapper.eq(EcgCaseResultEntity::getStatus, "DONE");
        queryWrapper.ne(EcgCaseResultEntity::getPredictedLabel, "SERVICE_UNAVAILABLE");
        queryWrapper.ne(EcgCaseResultEntity::getPredictedClass, "SERVICE_UNAVAILABLE");
        queryWrapper.isNotNull(EcgCaseResultEntity::getPredictedLabel);
        queryWrapper.orderByDesc(EcgCaseResultEntity::getCreatedAt);
        queryWrapper.last("LIMIT " + safeLimit);
        List<EcgCaseResultEntity> entities = caseResultMapper.selectList(queryWrapper);
        
        // 按疾病分类分组（优先使用纠正后的结果）
        Map<String, List<EcgCaseResultEntity>> groupedByDisease = entities.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        e -> DiagnosisLabelUtil.getChineseLabel(
                                e.getFinalLabel() != null && !e.getFinalLabel().isBlank() ? e.getFinalLabel() : e.getPredictedLabel(),
                                e.getFinalClass() != null && !e.getFinalClass().isBlank() ? e.getFinalClass() : e.getPredictedClass())
                ));
        
        return groupedByDisease.entrySet().stream()
                .map(entry -> {
                    String diseaseLabel = entry.getKey();
                    List<EcgCaseResultEntity> diseaseEntities = entry.getValue();
                    long totalCount = diseaseEntities.size();
                    long highCount = diseaseEntities.stream()
                            .filter(e -> "HIGH".equalsIgnoreCase(e.getFinalRiskLevel() != null && !e.getFinalRiskLevel().isBlank() ? e.getFinalRiskLevel() : e.getRiskLevel()))
                            .count();
                    long mediumCount = diseaseEntities.stream()
                            .filter(e -> "MEDIUM".equalsIgnoreCase(e.getFinalRiskLevel() != null && !e.getFinalRiskLevel().isBlank() ? e.getFinalRiskLevel() : e.getRiskLevel()))
                            .count();
                    long lowCount = diseaseEntities.stream()
                            .filter(e -> "LOW".equalsIgnoreCase(e.getFinalRiskLevel() != null && !e.getFinalRiskLevel().isBlank() ? e.getFinalRiskLevel() : e.getRiskLevel()))
                            .count();
                    return new ClusterStat(diseaseLabel, totalCount, highCount, mediumCount, lowCount);
                })
                .sorted((a, b) -> Long.compare(b.count(), a.count()))
                .toList();
    }

    @Override
    public List<RiskStat> getRiskStats(int limit) {
        int safeLimit = clampLimit(limit, 12, 500);
        LambdaQueryWrapper<EcgCaseResultEntity> queryWrapper = new LambdaQueryWrapper<>();
        String tenantId = resolveTenantId();
        if (isGlobalTenant(tenantId)) {
            // GLOBAL 租户（admin）可以看到所有数据
        } else {
            // 普通租户可以看到自己租户的数据 + GLOBAL 租户的数据
            queryWrapper.in(EcgCaseResultEntity::getTenantId, tenantId, "GLOBAL");
        }
        queryWrapper.eq(EcgCaseResultEntity::getStatus, "DONE");
        queryWrapper.ne(EcgCaseResultEntity::getPredictedLabel, "SERVICE_UNAVAILABLE");
        queryWrapper.ne(EcgCaseResultEntity::getPredictedClass, "SERVICE_UNAVAILABLE");
        queryWrapper.isNotNull(EcgCaseResultEntity::getPredictedLabel);
        queryWrapper.orderByDesc(EcgCaseResultEntity::getCreatedAt);
        queryWrapper.last("LIMIT " + safeLimit);
        List<EcgCaseResultEntity> entities = caseResultMapper.selectList(queryWrapper);
        
        Map<String, Long> riskCounts = entities.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        e -> {
                            String effective = e.getFinalRiskLevel() != null && !e.getFinalRiskLevel().isBlank()
                                    ? e.getFinalRiskLevel() : e.getRiskLevel();
                            return effective != null ? effective.toUpperCase() : "UNKNOWN";
                        },
                        java.util.stream.Collectors.counting()
                ));
        
        Map<String, String> riskLabels = new HashMap<>();
        riskLabels.put("HIGH", "高风险");
        riskLabels.put("MEDIUM", "中风险");
        riskLabels.put("LOW", "低风险");
        riskLabels.put("UNKNOWN", "未知");
        
        List<String> priority = Arrays.asList("HIGH", "MEDIUM", "LOW", "UNKNOWN");
        
        return priority.stream()
                .filter(risk -> riskCounts.containsKey(risk))
                .map(risk -> new RiskStat(
                        risk,
                        riskLabels.getOrDefault(risk, risk),
                        riskCounts.get(risk)
                ))
                .toList();
    }

    @Override
    public Optional<EcgCaseResultEntity> getResultByRequestId(String requestId) {
        EcgCaseResultEntity entity = caseResultMapper.selectByRequestId(requestId);
        return Optional.ofNullable(entity);
    }

    @Override
    public List<EcgCaseResultEntity> getRecentResults(int limit) {
        int safeLimit = clampLimit(limit, 12, 500);
        LambdaQueryWrapper<EcgCaseResultEntity> queryWrapper = new LambdaQueryWrapper<>();
        String tenantId = resolveTenantId();
        if (isGlobalTenant(tenantId)) {
            // GLOBAL 租户（admin）可以看到所有数据
        } else {
            // 普通租户可以看到自己租户的数据 + GLOBAL 租户的数据
            queryWrapper.in(EcgCaseResultEntity::getTenantId, tenantId, "GLOBAL");
        }
        queryWrapper.eq(EcgCaseResultEntity::getStatus, "DONE");
        queryWrapper.orderByDesc(EcgCaseResultEntity::getCreatedAt);
        queryWrapper.last("LIMIT " + safeLimit);
        return caseResultMapper.selectList(queryWrapper);
    }

    private String signalHash(AnalyzeRequest request) {
        StringBuilder builder = new StringBuilder();
        for (List<Double> lead : request.signal()) {
            if (lead != null && !lead.isEmpty()) {
                builder.append(lead.get(0));
            }
            builder.append(';');
        }
        builder.append('|').append(request.samplingRate()).append('|').append(request.patientId());
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(builder.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            return Integer.toHexString(builder.toString().hashCode());
        }
    }

    private String extractDeviceId(AnalyzeRequest request) {
        if (request == null || request.metadata() == null) {
            return null;
        }
        String value = request.metadata().get("deviceId");
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String extractSourceType(AnalyzeRequest request) {
        if (request == null) {
            return DEFAULT_SOURCE;
        }
        if (request.sourceType() != null && !request.sourceType().isBlank()) {
            return request.sourceType();
        }
        if (request.metadata() == null) {
            return DEFAULT_SOURCE;
        }
        String value = request.metadata().get("source");
        if (value == null) {
            return DEFAULT_SOURCE;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? DEFAULT_SOURCE : trimmed;
    }

    private String extractCreatedBy(AnalyzeRequest request) {
        if (request == null) {
            return null;
        }
        if (request.createdBy() != null && !request.createdBy().isBlank()) {
            return request.createdBy();
        }
        if (request.metadata() == null) {
            return null;
        }
        String value = request.metadata().get("createdBy");
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Override
    public CaseResultResponse updateFinalDiagnosis(String requestId, String finalClass, String finalLabel, String finalRiskLevel, String doctorComment) {
        LambdaQueryWrapper<EcgCaseResultEntity> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(EcgCaseResultEntity::getRequestId, requestId);
        // 医生终审必须限定在自身租户范围内（GLOBAL 管理员除外），防止跨租户篡改诊断
        String tenantId = resolveTenantId();
        if (!isGlobalTenant(tenantId)) {
            queryWrapper.eq(EcgCaseResultEntity::getTenantId, tenantId);
        }
        EcgCaseResultEntity entity = caseResultMapper.selectOne(queryWrapper);
        if (entity == null) {
            throw new RuntimeException("Case not found: " + requestId);
        }
        // 影响行数 CAS 重试：冲突（0 行）时重读最新 version 基线再试，防止并发复核静默丢更新。
        // 重读 fresh 而非复用旧 entity：冲突说明别处已更新过这条记录，以库内最新行为基线只叠加本次医生输入，
        // 是"合并"而不是"覆盖"
        for (int attempt = 1; attempt <= 3; attempt++) {
            EcgCaseResultEntity fresh = caseResultMapper.selectById(entity.getId());
            if (fresh == null) {
                throw new RuntimeException("Case not found: " + requestId);
            }
            if (finalClass != null) fresh.setFinalClass(finalClass);
            if (finalLabel != null) fresh.setFinalLabel(finalLabel);
            if (finalRiskLevel != null) fresh.setFinalRiskLevel(finalRiskLevel);
            if (doctorComment != null) fresh.setDoctorComment(doctorComment);
            fresh.setUpdatedAt(java.time.OffsetDateTime.now());
            int rows = caseResultMapper.updateById(fresh);
            if (rows > 0) {
                logger.info("Updated final diagnosis for requestId: {}, finalClass={}, finalLabel={}, attempt={}",
                        requestId, finalClass, finalLabel, attempt);
                return mapToResponse(fresh);
            }
            logger.warn("Optimistic lock conflict on updateFinalDiagnosis (attempt {}/3): requestId={}", attempt, requestId);
            try {
                Thread.sleep(50L * attempt);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new RuntimeException("Interrupted during optimistic lock retry", ie);
            }
        }
        throw new RuntimeException("Concurrent update conflict after 3 retries: requestId=" + requestId);
    }
}
