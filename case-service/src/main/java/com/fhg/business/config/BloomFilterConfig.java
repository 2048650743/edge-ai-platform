package com.fhg.business.config;

import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class BloomFilterConfig {
    private static final Logger logger = LoggerFactory.getLogger(BloomFilterConfig.class);
    
    private static final String BLOOM_FILTER_NAME = "ecg:requestId:bloom";
    
    // 预计插入元素数量
    private static final long EXPECTED_INSERTIONS = 1_000_000;
    
    // 误判率 (0.01 = 1%)
    private static final double FALSE_POSITIVE_PROBABILITY = 0.01;

    @Bean
    public RBloomFilter<String> requestIdBloomFilter(RedissonClient redissonClient) {
        RBloomFilter<String> bloomFilter = redissonClient.getBloomFilter(BLOOM_FILTER_NAME);
        
        boolean initialized = bloomFilter.tryInit(EXPECTED_INSERTIONS, FALSE_POSITIVE_PROBABILITY);
        
        if (initialized) {
            logger.info("布隆过滤器初始化成功 - 预期元素数量: {}, 误判率: {}", 
                EXPECTED_INSERTIONS, FALSE_POSITIVE_PROBABILITY);
        } else {
            logger.info("布隆过滤器已存在，复用现有过滤器");
        }
        
        return bloomFilter;
    }
}