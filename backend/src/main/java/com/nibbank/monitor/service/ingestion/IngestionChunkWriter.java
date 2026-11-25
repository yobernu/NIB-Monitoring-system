package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.ResponseCodeDictionary;
import com.nibbank.monitor.service.RuleAlertPublisher;
import com.nibbank.monitor.service.TransactionCorrelationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Writes one chunk of prepared entries in a single transaction:
 * <ol>
 *   <li>log rows (multi-row JDBC batches thanks to pooled keys, see {@code IdBlocks});</li>
 *   <li>transaction correlation for every transaction reference in the chunk (one look-up query);</li>
 *   <li>alerts for <b>live</b> failures only, de-duplicated per node, service and level
 *       ({@code LOG:<node>:<service>:<level>}); failures older than the live window are counted on the job and
 *       summarised once when it finishes (a back-filled file must not page anyone a thousand times);</li>
 *   <li>per-node counters as atomic increments; a live CRITICAL entry degrades an ONLINE node;</li>
 *   <li>the job's resume point and counters.</li>
 * </ol>
 * Because all of this commits together, a crash can never leave a chunk half-written or recorded twice.
 * <p>
 * An entry is <i>live</i> when its time stamp is no older than {@code nib.alerts.live-window-minutes} plus the
 * node's expected delivery interval before it arrived; a window of 0 treats every entry as live. A failure is an ERROR / CRITICAL entry whose own response
 * code does not say success (the SuperApp channel logs successful payments at ERROR).
 */
@Component
public class IngestionChunkWriter {

    private final LogEntryRepository logEntryRepository;
    private final TransactionCorrelationService correlationService;
    private final RuleAlertPublisher alerts;
    private final ServerNodeRepository serverNodeRepository;
    private final IngestionJobRepository jobRepository;
    private final Clock clock;
    private final int liveWindowMinutes;

    public IngestionChunkWriter(LogEntryRepository logEntryRepository,
                                TransactionCorrelationService correlationService,
                                RuleAlertPublisher alerts,
                                ServerNodeRepository serverNodeRepository,
                                IngestionJobRepository jobRepository,
                                Clock clock,
                                @Value("${nib.alerts.live-window-minutes:15}") int liveWindowMinutes) {
        this.logEntryRepository = logEntryRepository;
        this.correlationService = correlationService;
        this.alerts = alerts;
        this.serverNodeRepository = serverNodeRepository;
        this.jobRepository = jobRepository;
        this.clock = clock;
        this.liveWindowMinutes = Math.max(0, liveWindowMinutes);
    }

    @Transactional
    public List<LogEntry> write(List<PreparedLine> lines, boolean isOnline, ChunkProgress progress) {
        List<LogEntry> entries = new ArrayList<>(lines.size());
        long historicalErrors = 0;
        if (!lines.isEmpty()) {
            for (PreparedLine line : lines) {
                entries.add(line.toEntity(isOnline));
            }
            logEntryRepository.saveAll(entries);
            correlationService.correlateAll(entries);

            Map<String, long[]> perServer = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (int i = 0; i < entries.size(); i++) {
                LogEntry e = entries.get(i);
                boolean errorLevel = e.getLogLevel() == LogLevel.ERROR || e.getLogLevel() == LogLevel.CRITICAL;
                boolean live = isLive(e, lines.get(i));
                long[] c = perServer.computeIfAbsent(e.getServerName(), k -> new long[3]);
                c[0]++;
                if (errorLevel) {
                    c[1]++;
                }
                if (isFailure(e)) {
                    if (live) {
                        raise(e);
                        if (e.getLogLevel() == LogLevel.CRITICAL) {
                            c[2] = 1;
                        }
                    } else {
                        historicalErrors++;
                    }
                }
            }
            // Sorted map: concurrent writers lock node rows in the same order
            LocalDateTime now = LocalDateTime.now(clock);
            perServer.forEach((server, c) -> serverNodeRepository.recordIngestion(server, c[0], c[1], c[2] > 0, now));
        }
        if (progress.tracked()) {
            jobRepository.recordProgress(progress.jobId(), progress.linesRead(), progress.processedBytes(),
                progress.ingested(), progress.filtered(), progress.skipped(), progress.redacted(), progress.futureDated(),
                historicalErrors, LocalDateTime.now(clock));
        }
        return entries;
    }

    boolean isLive(LogEntry e, PreparedLine line) {
        if (liveWindowMinutes == 0) {
            return true;
        }
        Integer interval = line.node().expectedIntervalMinutes();
        LocalDateTime arrived = line.receivedAt() != null ? line.receivedAt() : LocalDateTime.now(clock);
        LocalDateTime cutoff = arrived.minusMinutes(liveWindowMinutes + (interval == null ? 0L : interval));
        return !e.getTimestamp().isBefore(cutoff);
    }

    static boolean isFailure(LogEntry e) {
        if (e.getLogLevel() != LogLevel.ERROR && e.getLogLevel() != LogLevel.CRITICAL) {
            return false;
        }
        return ResponseCodeDictionary.outcomeOf(e.getResponseCode()) != ResponseCodeDictionary.Outcome.SUCCESS
            && ResponseCodeDictionary.outcomeOf(e.getExecutionStatus()) != ResponseCodeDictionary.Outcome.SUCCESS;
    }

    private void raise(LogEntry e) {
        AlertSeverity severity = e.getLogLevel() == LogLevel.CRITICAL ? AlertSeverity.CRITICAL : AlertSeverity.HIGH;
        String description = e.getMessage();
        if (e.getExceptionDetails() != null) {
            description += "\nException: " + e.getExceptionDetails();
        }
        alerts.raise("LOG:" + e.getServerName() + ":" + e.getServiceName() + ":" + e.getLogLevel(), severity,
            e.getServerName(), e.getServiceName(), e.getTransactionId(), e.getId(),
            String.format("[%s Alert] %s on %s", severity, e.getServiceName(), e.getServerName()),
            PreparedLine.clipText(description));
    }
}
