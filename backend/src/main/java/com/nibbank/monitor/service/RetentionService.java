package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.IngestionJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Data retention (Phase 3). Opt-in ({@code nib.retention.enabled}); runs nightly and on demand by an admin.
 * <ul>
 *   <li>log lines older than {@code logs-days};</li>
 *   <li>transaction traces (with their hops) that started more than {@code traces-days} ago;</li>
 *   <li>alerts older than {@code alerts-days} that are acknowledged and not linked to an incident;</li>
 *   <li>finished ingestion-job records older than {@code logs-days};</li>
 *   <li>archived watcher files (raw log copies in {@code processed/} and {@code failed/}) older than {@code logs-days}.</li>
 * </ul>
 * The PII audit ledger, incidents, users and configuration are <b>never</b> purged. Deletes run in small
 * batches (one short transaction each) so ingestion and dashboards are not blocked; every run is written to
 * the security audit log.
 */
@Service
public class RetentionService {

    private static final Logger log = LoggerFactory.getLogger(RetentionService.class);
    private static final Logger securityAudit = LoggerFactory.getLogger("SECURITY_AUDIT");

    public record Settings(boolean enabled, int logsDays, int tracesDays, int alertsDays, int batchSize, String cron) {
    }

    public record Run(LocalDateTime startedAt, LocalDateTime finishedAt, String triggeredBy,
                      long logsDeleted, long tracesDeleted, long hopsDeleted, long alertsDeleted, long jobsDeleted,
                      long filesDeleted) {
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final IngestionJobRepository jobRepository;
    private final Settings settings;
    private final Clock clock;
    private final java.util.List<java.nio.file.Path> watchDirectories;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicReference<Run> lastRun = new AtomicReference<>();

    @org.springframework.beans.factory.annotation.Autowired
    public RetentionService(JdbcTemplate jdbc, TransactionTemplate tx, IngestionJobRepository jobRepository,
                            @Value("${nib.retention.enabled:false}") boolean enabled,
                            @Value("${nib.retention.logs-days:180}") int logsDays,
                            @Value("${nib.retention.traces-days:180}") int tracesDays,
                            @Value("${nib.retention.alerts-days:365}") int alertsDays,
                            @Value("${nib.retention.batch-size:5000}") int batchSize,
                            @Value("${nib.retention.cron:0 30 2 * * *}") String cron,
                            @Value("${nib.log.watcher.directories:./data/logs/watch/incoming}") List<String> watchDirectories) {
        this(jdbc, tx, jobRepository, new Settings(enabled, logsDays, tracesDays, alertsDays, batchSize, cron), Clock.systemDefaultZone(),
            watchDirectories);
    }

    RetentionService(JdbcTemplate jdbc, TransactionTemplate tx, IngestionJobRepository jobRepository, Settings settings, Clock clock,
                     List<String> watchDirectories) {
        if (settings.logsDays() < 1 || settings.tracesDays() < 1 || settings.alertsDays() < 1) {
            throw new IllegalStateException("nib.retention.*-days must be at least 1");
        }
        this.jdbc = jdbc;
        this.tx = tx;
        this.jobRepository = jobRepository;
        this.settings = new Settings(settings.enabled(), settings.logsDays(), settings.tracesDays(), settings.alertsDays(),
            Math.max(100, Math.min(settings.batchSize(), 50_000)), settings.cron());
        this.clock = clock;
        this.watchDirectories = watchDirectories.stream().map(String::trim).filter(d -> !d.isEmpty()).distinct()
            .map(d -> java.nio.file.Paths.get(d).toAbsolutePath().normalize()).toList();
    }

    public Settings settings() {
        return settings;
    }

    public Run lastRun() {
        return lastRun.get();
    }

    @Scheduled(cron = "${nib.retention.cron:0 30 2 * * *}")
    public void scheduledPurge() {
        if (settings.enabled()) {
            try {
                purge("scheduler");
            } catch (RuntimeException e) {
                log.error("Scheduled retention purge failed", e);
            }
        }
    }

    public Run purge(String triggeredBy) {
        if (!settings.enabled()) {
            throw ApiException.conflict("Data retention is disabled on this deployment (nib.retention.enabled=false)");
        }
        if (!running.compareAndSet(false, true)) {
            throw ApiException.conflict("A retention purge is already running");
        }
        try {
            LocalDateTime started = LocalDateTime.now(clock);
            LocalDateTime logCutoff = started.minusDays(settings.logsDays());
            LocalDateTime traceCutoff = started.minusDays(settings.tracesDays());
            LocalDateTime alertCutoff = started.minusDays(settings.alertsDays());

            long logs = deleteInBatches("SELECT id FROM logs WHERE timestamp < ? ORDER BY id LIMIT ?", "logs", logCutoff);
            long[] traces = purgeTraces(traceCutoff);
            long alerts = deleteInBatches(
                "SELECT id FROM alerts WHERE created_at < ? AND acknowledged = TRUE AND incident_id IS NULL ORDER BY id LIMIT ?",
                "alerts", alertCutoff);
            Integer jobs = tx.execute(s -> jobRepository.deleteFinishedBefore(logCutoff,
                EnumSet.of(IngestionJob.Status.COMPLETED, IngestionJob.Status.FAILED)));

            long files = purgeArchivedFiles(logCutoff);

            Run run = new Run(started, LocalDateTime.now(clock), triggeredBy, logs, traces[0], traces[1], alerts,
                jobs == null ? 0 : jobs, files);
            lastRun.set(run);
            securityAudit.info("RETENTION_PURGE by={} logsBefore={} logs={} traces={} hops={} alerts={} jobs={} files={}",
                triggeredBy, logCutoff, logs, traces[0], traces[1], alerts, run.jobsDeleted(), files);
            return run;
        } finally {
            running.set(false);
        }
    }

    /** Watcher archives hold raw log copies (customer data): they follow the log retention period. */
    private long purgeArchivedFiles(LocalDateTime cutoff) {
        long cutoffMillis = cutoff.atZone(clock.getZone()).toInstant().toEpochMilli();
        long deleted = 0;
        for (java.nio.file.Path dir : watchDirectories) {
            for (String archive : List.of("processed", "failed")) {
                java.nio.file.Path folder = dir.resolve(archive);
                if (!java.nio.file.Files.isDirectory(folder)) {
                    continue;
                }
                try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.list(folder)) {
                    for (java.nio.file.Path file : files.filter(java.nio.file.Files::isRegularFile).toList()) {
                        if (java.nio.file.Files.getLastModifiedTime(file).toMillis() < cutoffMillis && java.nio.file.Files.deleteIfExists(file)) {
                            deleted++;
                        }
                    }
                } catch (java.io.IOException e) {
                    log.warn("Retention could not clean {}: {}", folder, e.getMessage());
                }
            }
        }
        return deleted;
    }

    private long deleteInBatches(String selectIds, String table, LocalDateTime cutoff) {
        long total = 0;
        while (true) {
            List<Long> ids = jdbc.queryForList(selectIds, Long.class, cutoff, settings.batchSize());
            if (ids.isEmpty()) {
                return total;
            }
            String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
            Integer deleted = tx.execute(s -> jdbc.update("DELETE FROM " + table + " WHERE id IN (" + in + ")"));
            total += deleted == null ? 0 : deleted;
            if (ids.size() < settings.batchSize()) {
                return total;
            }
        }
    }

    private long[] purgeTraces(LocalDateTime cutoff) {
        long traces = 0;
        long hops = 0;
        while (true) {
            List<Long> ids = jdbc.queryForList("SELECT id FROM transaction_traces WHERE start_time < ? ORDER BY id LIMIT ?",
                Long.class, cutoff, settings.batchSize());
            if (ids.isEmpty()) {
                return new long[] {traces, hops};
            }
            String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
            long[] r = tx.execute(s -> new long[] {
                jdbc.update("DELETE FROM transaction_hops WHERE trace_id IN (" + in + ")"),
                jdbc.update("DELETE FROM transaction_traces WHERE id IN (" + in + ")")});
            hops += r[0];
            traces += r[1];
            if (ids.size() < settings.batchSize()) {
                return new long[] {traces, hops};
            }
        }
    }

    /** Admin view of the policy and the last run. */
    public Map<String, Object> describe() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("enabled", settings.enabled());
        body.put("logsDays", settings.logsDays());
        body.put("tracesDays", settings.tracesDays());
        body.put("alertsDays", settings.alertsDays());
        body.put("schedule", settings.cron());
        body.put("neverPurged", List.of("pii_audit_logs", "incidents", "users", "roles", "system_configs"));
        body.put("lastRun", lastRun.get());
        return body;
    }
}
