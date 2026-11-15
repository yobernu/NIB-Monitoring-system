package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.TransactionTraceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Time-bucketed telemetry for the dashboard charts.
 * Buckets: hourly for 24h, daily for 7d / 30d. Every bucket in the range is returned (zero-filled),
 * oldest first. Aggregation happens in the database (GROUP BY date parts over the indexed timestamp),
 * so the cost does not grow with the number of stored log lines.
 */
@Service
public class TelemetryTrendService {

    public enum Range {
        H24("24h", 24, ChronoUnit.HOURS),
        D7("7d", 7, ChronoUnit.DAYS),
        D30("30d", 30, ChronoUnit.DAYS);

        final String code;
        final int buckets;
        final ChronoUnit unit;

        Range(String code, int buckets, ChronoUnit unit) {
            this.code = code;
            this.buckets = buckets;
            this.unit = unit;
        }

        public static Range parse(String value) {
            String v = value == null ? "24h" : value.trim().toLowerCase(Locale.ROOT);
            for (Range r : values()) {
                if (r.code.equals(v)) return r;
            }
            throw ApiException.badRequest("Parameter 'range' must be one of: 24h, 7d, 30d");
        }

        public String bucketName() {
            return unit == ChronoUnit.HOURS ? "HOUR" : "DAY";
        }
    }

    public record LogPoint(LocalDateTime bucketStart, long info, long warn, long error, long critical, long total) {
    }

    public record TxPoint(LocalDateTime bucketStart, long success, long failed, long inProgress, long total, Double avgLatencyMs) {
    }

    public record Series<T>(String range, String bucket, List<T> points) {
    }

    private final LogEntryRepository logEntryRepository;
    private final TransactionTraceRepository traceRepository;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public TelemetryTrendService(LogEntryRepository logEntryRepository, TransactionTraceRepository traceRepository) {
        this(logEntryRepository, traceRepository, Clock.systemDefaultZone());
    }

    TelemetryTrendService(LogEntryRepository logEntryRepository, TransactionTraceRepository traceRepository, Clock clock) {
        this.logEntryRepository = logEntryRepository;
        this.traceRepository = traceRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    @org.springframework.cache.annotation.Cacheable(cacheNames = com.nibbank.monitor.config.CacheConfig.LOG_TREND, key = "#range", sync = true)
    public Series<LogPoint> logVolume(Range range) {
        List<LocalDateTime> buckets = buckets(range);
        Map<LocalDateTime, long[]> counts = new LinkedHashMap<>(); // info, warn, error, critical
        buckets.forEach(b -> counts.put(b, new long[4]));

        for (Object[] row : logEntryRepository.countByHourAndLevelSince(buckets.get(0))) {
            LocalDateTime bucket = bucketOf(range, row);
            long[] c = counts.get(bucket);
            if (c == null) continue; // e.g. future-dated lines
            LogLevel level = (LogLevel) row[4];
            long n = ((Number) row[5]).longValue();
            switch (level) {
                case INFO -> c[0] += n;
                case WARN -> c[1] += n;
                case ERROR -> c[2] += n;
                case CRITICAL -> c[3] += n;
            }
        }

        List<LogPoint> points = new ArrayList<>(buckets.size());
        counts.forEach((b, c) -> points.add(new LogPoint(b, c[0], c[1], c[2], c[3], c[0] + c[1] + c[2] + c[3])));
        return new Series<>(range.code, range.bucketName(), points);
    }

    @Transactional(readOnly = true)
    @org.springframework.cache.annotation.Cacheable(cacheNames = com.nibbank.monitor.config.CacheConfig.TX_TREND, key = "#range", sync = true)
    public Series<TxPoint> transactionOutcomes(Range range) {
        List<LocalDateTime> buckets = buckets(range);
        Map<LocalDateTime, long[]> counts = new LinkedHashMap<>(); // success, failed, inProgress, other, latencySum, latencyCount
        buckets.forEach(b -> counts.put(b, new long[6]));

        for (Object[] row : traceRepository.countByHourAndStatusSince(buckets.get(0))) {
            LocalDateTime bucket = bucketOf(range, row);
            long[] c = counts.get(bucket);
            if (c == null) continue;
            String status = String.valueOf(row[4]);
            long n = ((Number) row[5]).longValue();
            switch (status) {
                case "SUCCESS" -> c[0] += n;
                case "FAILED" -> c[1] += n;
                case "IN_PROGRESS" -> c[2] += n;
                default -> c[3] += n;
            }
            c[4] += row[6] == null ? 0 : ((Number) row[6]).longValue();
            c[5] += row[7] == null ? 0 : ((Number) row[7]).longValue();
        }

        List<TxPoint> points = new ArrayList<>(buckets.size());
        counts.forEach((b, c) -> {
            Double avg = c[5] == 0 ? null : Math.round((double) c[4] / c[5] * 10.0) / 10.0;
            points.add(new TxPoint(b, c[0], c[1], c[2], c[0] + c[1] + c[2] + c[3], avg));
        });
        return new Series<>(range.code, range.bucketName(), points);
    }

    /** Bucket starts, oldest first, ending with the bucket that contains "now". */
    List<LocalDateTime> buckets(Range range) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime last = range.unit == ChronoUnit.HOURS ? now.truncatedTo(ChronoUnit.HOURS) : now.truncatedTo(ChronoUnit.DAYS);
        List<LocalDateTime> list = new ArrayList<>(range.buckets);
        for (int i = range.buckets - 1; i >= 0; i--) {
            list.add(last.minus(i, range.unit));
        }
        return list;
    }

    /** Row layout: [year, month, day, hour, ...]. */
    private static LocalDateTime bucketOf(Range range, Object[] row) {
        int year = ((Number) row[0]).intValue();
        int month = ((Number) row[1]).intValue();
        int day = ((Number) row[2]).intValue();
        int hour = range.unit == ChronoUnit.HOURS ? ((Number) row[3]).intValue() : 0;
        return LocalDateTime.of(year, month, day, hour, 0);
    }
}
