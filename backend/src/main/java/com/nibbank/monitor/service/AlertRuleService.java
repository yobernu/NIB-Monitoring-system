package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.entity.TransactionHop;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.repository.AlertEventRepository;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.repository.TransactionTraceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.nibbank.monitor.settings.SettingKeys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

/**
 * FR-6.1 threshold monitoring. Evaluated every {@code nib.alerts.rules.interval-ms} (default 60 s):
 * <ul>
 *   <li><b>BURST</b> – more than {@code burst-threshold} ERROR/CRITICAL lines on one server within {@code window-seconds};</li>
 *   <li><b>LATENCY</b> – a transaction whose end-to-end latency exceeds {@code latency-threshold-ms};</li>
 *   <li><b>NODE_STATUS</b> – a server in DEGRADED or OFFLINE state;</li>
 *   <li><b>SILENCE</b> – nothing arrived from a server for {@code silence-minutes} (0 = disabled, the default); per-node
 *       delivery intervals are checked by {@link IngestionRuleService}.</li>
 * </ul>
 * Each finding carries a rule key; a new alert is raised only when no unacknowledged alert with the same key
 * exists and none was raised within {@code cooldown-minutes}, so an ongoing problem produces one alert, not a flood.
 */
@Service
public class AlertRuleService {

    private static final Logger log = LoggerFactory.getLogger(AlertRuleService.class);
    static final String RULES_SERVICE = RuleAlertPublisher.RULES_SERVICE;

    private final LogEntryRepository logRepository;
    private final TransactionTraceRepository traceRepository;
    private final ServerNodeRepository serverRepository;
    private final AlertEventRepository alertRepository;
    private final AlertingService alertingService;
    /** Re-read before every evaluation, so a change on the settings page applies to the next run. */
    private final Supplier<Settings> settingsSource;
    private final Clock clock;
    private final RuleAlertPublisher publisher;

    /** Rule thresholds (settings page, group "Alert rules"). */
    public record Settings(boolean enabled, int burstThreshold, int windowSeconds, long latencyThresholdMs,
                           int cooldownMinutes, int silenceMinutes, boolean autoDispatchCritical) {

        static Settings from(SettingsService s) {
            return new Settings(
                s.flag(SettingKeys.ALERT_RULES_ENABLED),
                s.integer(SettingKeys.ALERT_RULES_BURST_THRESHOLD),
                s.integer(SettingKeys.ALERT_RULES_WINDOW_SECONDS),
                s.number(SettingKeys.ALERT_RULES_LATENCY_THRESHOLD_MS),
                s.integer(SettingKeys.ALERT_RULES_COOLDOWN_MINUTES),
                s.integer(SettingKeys.ALERT_RULES_SILENCE_MINUTES),
                s.flag(SettingKeys.ALERT_EMAIL_AUTO_CRITICAL));
        }
    }

    @Autowired
    public AlertRuleService(LogEntryRepository logRepository,
                            TransactionTraceRepository traceRepository,
                            ServerNodeRepository serverRepository,
                            AlertEventRepository alertRepository,
                            AlertingService alertingService,
                            Clock clock,
                            SettingsService settings) {
        this(logRepository, traceRepository, serverRepository, alertRepository, alertingService,
            () -> Settings.from(settings), clock);
    }

    /** Fixed thresholds (tests). */
    AlertRuleService(LogEntryRepository logRepository, TransactionTraceRepository traceRepository,
                     ServerNodeRepository serverRepository, AlertEventRepository alertRepository,
                     AlertingService alertingService, Settings settings, Clock clock) {
        this(logRepository, traceRepository, serverRepository, alertRepository, alertingService, () -> settings, clock);
    }

    private AlertRuleService(LogEntryRepository logRepository, TransactionTraceRepository traceRepository,
                             ServerNodeRepository serverRepository, AlertEventRepository alertRepository,
                             AlertingService alertingService, Supplier<Settings> settingsSource, Clock clock) {
        this.logRepository = logRepository;
        this.traceRepository = traceRepository;
        this.serverRepository = serverRepository;
        this.alertRepository = alertRepository;
        this.alertingService = alertingService;
        this.settingsSource = settingsSource;
        this.clock = clock;
        this.publisher = new RuleAlertPublisher(alertRepository, clock,
            (java.util.function.IntSupplier) () -> settingsSource.get().cooldownMinutes());
    }

    /** The thresholds in force right now. */
    Settings settings() {
        return settingsSource.get();
    }

    @Scheduled(fixedDelayString = "${nib.alerts.rules.interval-ms:60000}", initialDelayString = "${nib.alerts.rules.initial-delay-ms:30000}")
    public void evaluateScheduled() {
        if (!settings().enabled()) {
            return;
        }
        try {
            List<AlertEvent> raised = evaluate();  // re-reads the thresholds; the pass below uses one snapshot
            if (!raised.isEmpty()) {
                log.info("Alert rules raised {} alert(s)", raised.size());
            }
        } catch (Exception e) {
            log.error("Alert rule evaluation failed", e);
        }
    }

    /**
     * Runs every rule once and returns the alerts that were newly raised.
     * <p>
     * The thresholds are read <b>once</b>, at the start of the pass, and the same snapshot is used by every rule
     * and in every alert's text. Re-reading them line by line would let a change saved on the settings page
     * mid-pass produce an alert whose wording contradicts the query that found it.
     */
    @Transactional
    public List<AlertEvent> evaluate() {
        Settings settings = settings();
        LocalDateTime now = LocalDateTime.now(clock);
        List<AlertEvent> raised = new ArrayList<>();
        burstRule(settings, now, raised);
        latencyRule(settings, now, raised);
        nodeStatusRule(now, raised);
        silenceRule(settings, now, raised);

        if (settings.autoDispatchCritical()) {
            raised.stream()
                .filter(a -> a.getSeverity() == AlertSeverity.CRITICAL)
                .forEach(a -> {
                    try {
                        alertingService.dispatchEmailNotification(a.getId());
                    } catch (Exception e) {
                        log.warn("Auto e-mail for alert {} failed: {}", a.getId(), e.getClass().getSimpleName());
                    }
                });
        }
        return raised;
    }

    private void burstRule(Settings settings, LocalDateTime now, List<AlertEvent> raised) {
        int windowSeconds = settings.windowSeconds();
        int threshold = settings.burstThreshold();
        LocalDateTime since = now.minusSeconds(windowSeconds);
        for (Object[] row : logRepository.countByServerSince(since, List.of(LogLevel.ERROR, LogLevel.CRITICAL))) {
            String server = (String) row[0];
            long count = ((Number) row[1]).longValue();
            if (server == null || count <= threshold) {
                continue;
            }
            AlertSeverity severity = count >= 2L * threshold ? AlertSeverity.CRITICAL : AlertSeverity.HIGH;
            raise(now, "BURST:" + server, severity, server, null,
                "[Error burst] " + server + ": " + count + " errors in " + windowSeconds + "s",
                count + " ERROR/CRITICAL log events on " + server + " within the last " + windowSeconds
                    + " seconds (threshold " + threshold + "). Investigate the node and its downstream dependencies.",
                raised);
        }
    }

    /**
     * Note that the look-back is the alert cooldown: a trace older than the cooldown has already had its chance to
     * raise an alert, so shortening the cooldown also narrows the window this rule examines.
     */
    private void latencyRule(Settings settings, LocalDateTime now, List<AlertEvent> raised) {
        long thresholdMs = settings.latencyThresholdMs();
        LocalDateTime since = now.minusMinutes(Math.max(settings.cooldownMinutes(), 1));
        for (TransactionTrace trace : traceRepository.findByTotalLatencyMsGreaterThanAndStartTimeGreaterThanEqual(thresholdMs, since)) {
            long latency = trace.getTotalLatencyMs() == null ? 0 : trace.getTotalLatencyMs();
            String slowest = trace.getHops() == null ? null : trace.getHops().stream()
                .filter(h -> h.getLatencyMs() != null)
                .max(Comparator.comparing(TransactionHop::getLatencyMs))
                .map(TransactionHop::getServerName)
                .orElse(null);
            String server = slowest != null ? slowest : trace.getHops() == null ? null : trace.getHops().stream()
                .map(TransactionHop::getServerName).filter(java.util.Objects::nonNull).findFirst().orElse(null);
            if (server == null) {
                continue; // a trace always has a hop; nothing to attribute otherwise
            }
            AlertSeverity severity = latency >= 2 * thresholdMs ? AlertSeverity.CRITICAL : AlertSeverity.HIGH;
            raise(now, "LATENCY:" + trace.getTransactionId(), severity, server, trace.getTransactionId(),
                "[High latency] " + trace.getTransactionId() + ": " + latency + " ms",
                "End-to-end latency " + latency + " ms exceeds the " + thresholdMs + " ms threshold."
                    + (slowest != null ? " Slowest hop: " + slowest + "." : ""),
                raised);
        }
    }

    private void nodeStatusRule(LocalDateTime now, List<AlertEvent> raised) {
        for (ServerNode node : serverRepository.findAll()) {
            String status = node.getStatus() == null ? "" : node.getStatus().toUpperCase();
            if (!status.equals("DEGRADED") && !status.equals("OFFLINE")) {
                continue;
            }
            AlertSeverity severity = status.equals("OFFLINE") ? AlertSeverity.CRITICAL : AlertSeverity.HIGH;
            raise(now, "NODE_STATUS:" + node.getName(), severity, node.getName(), null,
                "[Node " + status.toLowerCase() + "] " + node.getName(),
                node.getName() + " (" + node.getDisplayName() + ", " + node.getIpAddress() + ") is " + status + ".",
                raised);
        }
    }

    private void silenceRule(Settings settings, LocalDateTime now, List<AlertEvent> raised) {
        int silenceMinutes = settings.silenceMinutes();
        if (silenceMinutes <= 0) {
            return;
        }
        LocalDateTime threshold = now.minusMinutes(silenceMinutes);
        for (ServerNode node : serverRepository.findAll()) {
            if ("OFFLINE".equalsIgnoreCase(node.getStatus())) {
                continue; // already covered by NODE_STATUS
            }
            // Arrival time, not log time stamps: back-filled files and node clock skew must not fake or hide silence
            LocalDateTime latest = node.getLastHeartbeat();
            if (latest == null || latest.isBefore(threshold)) {
                raise(now, "SILENCE:" + node.getName(), AlertSeverity.MEDIUM, node.getName(), null,
                    "[No telemetry] " + node.getName() + " silent for " + silenceMinutes + "+ min",
                    "No log entries arrived from " + node.getName() + " since " + (latest == null ? "start-up" : latest.withNano(0)) + ".",
                    raised);
            }
        }
    }

    private void raise(LocalDateTime now, String ruleKey, AlertSeverity severity, String server, String txId,
                       String title, String description, List<AlertEvent> raised) {
        publisher.raise(ruleKey, severity, server, RULES_SERVICE, txId, title, description).ifPresent(raised::add);
    }
}
