package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.repository.AlertEventRepository;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.TransactionCorrelationService;
import com.nibbank.monitor.util.PiiMasker;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Writes one chunk of prepared log lines in a single transaction:
 * <ol>
 *   <li>log rows (multi-row JDBC batches thanks to pooled keys, see {@code IdBlocks});</li>
 *   <li>transaction correlation for every transaction ID in the chunk (one look-up query);</li>
 *   <li>one alert per ERROR / CRITICAL line (PII-masked);</li>
 *   <li>per-server counters as atomic increments (no read-modify-write, no lost updates);</li>
 *   <li>the job's resume point and counters.</li>
 * </ol>
 * Because all five commit together, a crash can never leave a chunk half-written or recorded twice.
 */
@Component
public class IngestionChunkWriter {

    private final LogEntryRepository logEntryRepository;
    private final TransactionCorrelationService correlationService;
    private final AlertEventRepository alertEventRepository;
    private final ServerNodeRepository serverNodeRepository;
    private final IngestionJobRepository jobRepository;

    public IngestionChunkWriter(LogEntryRepository logEntryRepository,
                                TransactionCorrelationService correlationService,
                                AlertEventRepository alertEventRepository,
                                ServerNodeRepository serverNodeRepository,
                                IngestionJobRepository jobRepository) {
        this.logEntryRepository = logEntryRepository;
        this.correlationService = correlationService;
        this.alertEventRepository = alertEventRepository;
        this.serverNodeRepository = serverNodeRepository;
        this.jobRepository = jobRepository;
    }

    @Transactional
    public List<LogEntry> write(List<PreparedLine> lines, boolean isOnline, ChunkProgress progress) {
        List<LogEntry> entries = new ArrayList<>(lines.size());
        if (!lines.isEmpty()) {
            for (PreparedLine line : lines) {
                entries.add(line.toEntity(isOnline));
            }
            logEntryRepository.saveAll(entries);
            correlationService.correlateAll(entries);

            List<AlertEvent> alerts = new ArrayList<>();
            for (LogEntry e : entries) {
                if (isFailure(e)) {
                    alerts.add(alertFor(e));
                }
            }
            if (!alerts.isEmpty()) {
                alertEventRepository.saveAll(alerts);
            }
            updateServerCounters(entries);
        }
        if (progress.tracked()) {
            jobRepository.recordProgress(progress.jobId(), progress.linesRead(), progress.processedBytes(),
                progress.ingested(), progress.filtered(), progress.skipped(), progress.redacted(), progress.futureDated(),
                LocalDateTime.now());
        }
        return entries;
    }

    private void updateServerCounters(List<LogEntry> entries) {
        // Case-insensitive like the column collation; sorted so concurrent writers lock rows in the same order
        Map<String, long[]> perServer = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (LogEntry e : entries) {
            long[] c = perServer.computeIfAbsent(e.getServerName(), k -> new long[3]);
            c[0]++;
            if (isFailure(e)) {
                c[1]++;
            }
            if (e.getLogLevel() == LogLevel.CRITICAL) {
                c[2]++;
            }
        }
        LocalDateTime now = LocalDateTime.now();
        perServer.forEach((server, c) -> serverNodeRepository.recordIngestion(server, c[0], c[1], c[2] > 0, now));
    }

    private static boolean isFailure(LogEntry e) {
        return e.getLogLevel() == LogLevel.ERROR || e.getLogLevel() == LogLevel.CRITICAL;
    }

    private static AlertEvent alertFor(LogEntry logEntry) {
        AlertSeverity severity = logEntry.getLogLevel() == LogLevel.CRITICAL ? AlertSeverity.CRITICAL : AlertSeverity.HIGH;
        String title = PreparedLine.clip(String.format("[%s Alert] %s on %s", severity, logEntry.getServiceName(), logEntry.getServerName()), 150);
        String desc = logEntry.getMessage();
        if (logEntry.getExceptionDetails() != null) {
            desc += "\nException: " + logEntry.getExceptionDetails();
        }
        // Alerts are e-mailed and shown to every operator: never persist customer PII in them
        desc = PiiMasker.maskText(desc);
        return new AlertEvent(title, PreparedLine.clipText(desc), severity, logEntry.getServerName(),
            logEntry.getServiceName(), logEntry.getTransactionId(), logEntry.getId());
    }
}
