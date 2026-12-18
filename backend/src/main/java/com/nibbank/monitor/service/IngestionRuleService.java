package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.ingestion.IngestionStatusService;
import com.nibbank.monitor.service.watcher.ScheduledLogWatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.nibbank.monitor.settings.SettingKeys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

/**
 * Alert rules for the folder data path (FR-6.1), evaluated with the other rules' cadence:
 * <ul>
 *   <li><b>SILENCE:&lt;node&gt;</b> – a node with an expected delivery interval delivered nothing for twice that interval;</li>
 *   <li><b>STUCK_FILE:&lt;node&gt;</b> – a file that cannot be moved, or that has kept changing for
 *       the configured stuck-delivery threshold (a live log written straight into the drop folder);</li>
 *   <li><b>DISK_LOW:&lt;area&gt;</b> – a watch folder or the upload spool has less than the configured low-disk floor.</li>
 * </ul>
 * Failed and rejected deliveries alert when they happen (INGESTION_FAILED / INGESTION_REJECTED). All alerts are
 * de-duplicated by rule key ({@link RuleAlertPublisher}).
 */
@Service
public class IngestionRuleService {

    private static final Logger log = LoggerFactory.getLogger(IngestionRuleService.class);
    /** Alerts about the monitoring host itself (its disks), not about a monitored node. */
    static final String MONITOR_HOST = "nib-monitor";

    private final ServerNodeRepository nodes;
    private final ScheduledLogWatcher watcher;
    private final IngestionStatusService status;
    private final RuleAlertPublisher alerts;
    private final Clock clock;
    private final BooleanSupplier enabled;
    private final IntSupplier stuckFileMinutes;

    @Autowired
    public IngestionRuleService(ServerNodeRepository nodes, ScheduledLogWatcher watcher, IngestionStatusService status,
                                RuleAlertPublisher alerts, Clock clock, SettingsService settings) {
        this(nodes, watcher, status, alerts, clock,
            () -> settings.flag(SettingKeys.ALERT_RULES_ENABLED),
            () -> settings.integer(SettingKeys.ALERT_RULES_STUCK_FILE_MINUTES));
    }

    /** Fixed thresholds (tests). */
    public IngestionRuleService(ServerNodeRepository nodes, ScheduledLogWatcher watcher, IngestionStatusService status,
                                RuleAlertPublisher alerts, Clock clock, boolean enabled, int stuckFileMinutes) {
        this(nodes, watcher, status, alerts, clock, () -> enabled, () -> stuckFileMinutes);
    }

    private IngestionRuleService(ServerNodeRepository nodes, ScheduledLogWatcher watcher, IngestionStatusService status,
                                 RuleAlertPublisher alerts, Clock clock, BooleanSupplier enabled, IntSupplier stuckFileMinutes) {
        this.nodes = nodes;
        this.watcher = watcher;
        this.status = status;
        this.alerts = alerts;
        this.clock = clock;
        this.enabled = enabled;
        this.stuckFileMinutes = stuckFileMinutes;
    }

    /** Minutes a delivery may keep changing before it is reported stuck (at least one). */
    private int stuckFileMinutes() {
        return Math.max(1, stuckFileMinutes.getAsInt());
    }

    @Scheduled(fixedDelayString = "${nib.alerts.rules.interval-ms:60000}", initialDelayString = "${nib.alerts.rules.initial-delay-ms:30000}")
    public void evaluateScheduled() {
        if (!enabled.getAsBoolean()) {
            return;
        }
        try {
            List<AlertEvent> raised = evaluate();
            if (!raised.isEmpty()) {
                log.info("Ingestion rules raised {} alert(s)", raised.size());
            }
        } catch (Exception e) {
            log.error("Ingestion rule evaluation failed", e);
        }
    }

    public List<AlertEvent> evaluate() {
        List<AlertEvent> raised = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now(clock);
        for (ServerNode n : nodes.findAll()) {
            if ("OFFLINE".equalsIgnoreCase(n.getStatus()) || !status.isSilent(n, now)) {
                continue;
            }
            alerts.raise("SILENCE:" + n.getName(), AlertSeverity.HIGH, n.getName(), null, null,
                "[No deliveries] " + n.getName() + " silent for " + (2 * n.getExpectedIntervalMinutes()) + "+ min",
                "No log file from " + n.getName() + " reached the watch folders since "
                    + (n.getLastFileReceivedAt() == null ? "the service started" : n.getLastFileReceivedAt().withNano(0))
                    + "; files are expected every " + n.getExpectedIntervalMinutes() + " minutes. Check the delivery job on the node.")
                .ifPresent(raised::add);
        }
        int stuckAfterMinutes = stuckFileMinutes();
        Instant cutoff = clock.instant().minus(Duration.ofMinutes(stuckAfterMinutes));
        for (Map.Entry<String, ScheduledLogWatcher.Backlog> e : watcher.backlog().entrySet()) {
            ScheduledLogWatcher.Backlog b = e.getValue();
            boolean waitingLong = Instant.ofEpochMilli(b.oldestSeenMs()).isBefore(cutoff);
            if (b.stuck() == 0 && !waitingLong) {
                continue;
            }
            alerts.raise("STUCK_FILE:" + e.getKey(), AlertSeverity.MEDIUM, e.getKey(), null, null,
                "[Delivery stuck] " + b.files() + " file(s) waiting for " + e.getKey(),
                b.files() + " file(s) for " + e.getKey() + " are waiting in the watch folders"
                    + (b.stuck() > 0 ? "; " + b.stuck() + " could not be moved (check folder permissions)" : "")
                    + (waitingLong ? "; one has kept changing for " + stuckAfterMinutes + "+ minutes — deliver closed files or "
                        + "copy them under a temporary name (*.part) and rename when complete" : "") + ".")
                .ifPresent(raised::add);
        }
        for (IngestionStatusService.Disk d : status.disks()) {
            if (d.low()) {
                alerts.raise("DISK_LOW:" + d.name(), AlertSeverity.CRITICAL, MONITOR_HOST, null, null,
                    "[Disk low] " + d.name() + ": " + (d.freeBytes() / (1024 * 1024)) + " MiB free",
                    "The " + d.name() + " storage of the monitoring server has " + (d.freeBytes() / (1024 * 1024))
                        + " MiB free (minimum " + (status.minFreeBytes() / (1024 * 1024)) + " MiB). Ingestion of large files "
                        + "may fail; free space or reduce nib.retention.archive-days.")
                    .ifPresent(raised::add);
            }
        }
        return raised;
    }
}
