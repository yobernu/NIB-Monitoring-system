package com.nibbank.monitor.service;

import com.nibbank.monitor.config.CacheConfig;
import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.repository.AlertEventRepository;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.TransactionHopRepository;
import com.nibbank.monitor.repository.TransactionTraceRepository;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Dashboard counters (FR-7.2). Each endpoint is answered by one grouped query (previously seven and
 * six separate COUNTs) and cached for {@code nib.cache.stats-ttl}. Results are unmodifiable because
 * the cached instance is shared between requests.
 */
@Service
@Transactional(readOnly = true)
public class TelemetryStatsService {

    private final LogEntryRepository logRepository;
    private final AlertEventRepository alertRepository;
    private final TransactionTraceRepository traceRepository;
    private final TransactionHopRepository hopRepository;

    public TelemetryStatsService(LogEntryRepository logRepository, AlertEventRepository alertRepository,
                                 TransactionTraceRepository traceRepository, TransactionHopRepository hopRepository) {
        this.logRepository = logRepository;
        this.alertRepository = alertRepository;
        this.traceRepository = traceRepository;
        this.hopRepository = hopRepository;
    }

    @Cacheable(cacheNames = CacheConfig.LOG_STATS, key = "'all'", sync = true)
    public Map<String, Object> logStats() {
        long total = 0, info = 0, warn = 0, error = 0, critical = 0, online = 0, historical = 0;
        for (Object[] row : logRepository.countGroupedByLevelAndOnline()) {
            LogLevel level = (LogLevel) row[0];
            boolean isOnline = Boolean.TRUE.equals(row[1]);
            long count = ((Number) row[2]).longValue();
            total += count;
            if (isOnline) {
                online += count;
            } else {
                historical += count;
            }
            switch (level) {
                case INFO -> info += count;
                case WARN -> warn += count;
                case ERROR -> error += count;
                case CRITICAL -> critical += count;
                default -> { }
            }
        }
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalLogs", total);
        stats.put("infoCount", info);
        stats.put("warnCount", warn);
        stats.put("errorCount", error);
        stats.put("criticalCount", critical);
        stats.put("onlineCount", online);
        stats.put("historicalCount", historical);
        stats.put("activeAlerts", alertRepository.countByAcknowledgedFalse());
        return Collections.unmodifiableMap(stats);
    }

    @Cacheable(cacheNames = CacheConfig.TX_STATS, key = "'all'", sync = true)
    public Map<String, Object> transactionStats() {
        long total = 0, success = 0, failed = 0, inProgress = 0, timedOut = 0;
        for (Object[] row : traceRepository.countGroupedByStatus()) {
            String status = (String) row[0];
            long count = ((Number) row[1]).longValue();
            total += count;
            if ("SUCCESS".equals(status)) {
                success = count;
            } else if ("FAILED".equals(status)) {
                failed = count;
            } else if ("IN_PROGRESS".equals(status)) {
                inProgress = count;
            } else if ("TIMED_OUT".equals(status)) {
                timedOut = count;
            }
        }
        Double avgLatency = traceRepository.getAverageLatencySince(LocalDateTime.now().minusHours(24));
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalTransactions", total);
        stats.put("successCount", success);
        stats.put("failedCount", failed);
        stats.put("inProgressCount", inProgress);
        stats.put("timedOutCount", timedOut);
        // null (not 0) when no transaction with a measured latency started in the last 24 hours
        stats.put("averageLatencyMs", avgLatency != null ? Math.round(avgLatency * 10.0) / 10.0 : null);
        stats.put("activeHops", hopRepository.count());
        return Collections.unmodifiableMap(stats);
    }
}
