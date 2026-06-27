package com.fhg.business.config;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.concurrent.ThreadPoolExecutor;

@Component
@EnableScheduling
public class ConcurrencyMonitor {

    private static final Logger logger = LoggerFactory.getLogger(ConcurrencyMonitor.class);

    private final HikariDataSource hikariDataSource;
    private final ThreadPoolTaskExecutor analyzeExecutor;
    private final ThreadPoolTaskExecutor queryExecutor;

    public ConcurrencyMonitor(
            DataSource dataSource,
            @Qualifier("analyzeTaskExecutor") TaskExecutor analyzeTaskExecutor,
            @Qualifier("queryTaskExecutor") TaskExecutor queryTaskExecutor
    ) {
        this.hikariDataSource = dataSource instanceof HikariDataSource hds ? hds : null;
        this.analyzeExecutor = analyzeTaskExecutor instanceof ThreadPoolTaskExecutor tpte ? tpte : null;
        this.queryExecutor = queryTaskExecutor instanceof ThreadPoolTaskExecutor tpte ? tpte : null;
    }

    @Scheduled(fixedRate = 30000, initialDelay = 60000)
    public void logHikariPoolMetrics() {
        if (hikariDataSource == null) {
            return;
        }
        HikariPoolMXBean pool = hikariDataSource.getHikariPoolMXBean();
        if (pool == null) {
            return;
        }
        logger.info("[HikariCP] active={}, idle={}, waiting={}, total={}, max={}, min={}",
                pool.getActiveConnections(),
                pool.getIdleConnections(),
                pool.getThreadsAwaitingConnection(),
                pool.getTotalConnections(),
                hikariDataSource.getMaximumPoolSize(),
                hikariDataSource.getMinimumIdle());
    }

    @Scheduled(fixedRate = 30000, initialDelay = 60000)
    public void logThreadPoolMetrics() {
        if (analyzeExecutor != null) {
            ThreadPoolExecutor pool = analyzeExecutor.getThreadPoolExecutor();
            logger.info("[analyze-pool] active={}, pool={}/{}, queue={}/{}, completed={}, rejected={}",
                    pool.getActiveCount(),
                    pool.getPoolSize(),
                    pool.getMaximumPoolSize(),
                    pool.getQueue().size(),
                    pool.getQueue().remainingCapacity() + pool.getQueue().size(),
                    pool.getCompletedTaskCount(),
                    pool.getTaskCount() - pool.getCompletedTaskCount() - pool.getActiveCount());
        }
        if (queryExecutor != null) {
            ThreadPoolExecutor pool = queryExecutor.getThreadPoolExecutor();
            logger.info("[query-pool] active={}, pool={}/{}, queue={}/{}, completed={}",
                    pool.getActiveCount(),
                    pool.getPoolSize(),
                    pool.getMaximumPoolSize(),
                    pool.getQueue().size(),
                    pool.getQueue().remainingCapacity() + pool.getQueue().size(),
                    pool.getCompletedTaskCount());
        }
    }
}
