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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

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
    private final Settings settings;
    private final Clock clock;
    private final RuleAlertPublisher publisher;

    /** Rule thresholds ({@code nib.alerts.rules.*}). */
    public record Settings(boolean enabled, int burstThreshold, int windowSeconds, long latencyThresholdMs,
                           int cooldownMinutes, int silenceMinutes, boolean autoDispatchCritical) {
    }

    @Autowired
    public AlertRuleService(LogEntryRepository logRepository,
                            TransactionTraceRepository traceRepository,
                            ServerNodeRepository serverRepository,
                            AlertEventRepository alertRepository,
                            AlertingService alertingService,
                            Clock clock,
                            @Value("${nib.alerts.rules.enabled:true}") boolean enabled,
                            @Value("${nib.alerts.rules.burst-threshold:5}") int burstThreshold,
                            @Value("${nib.alerts.rules.window-seconds:60}") int windowSeconds,
                            @Value("${nib.alerts.rules.latency-threshold-ms:3500}") long latencyThresholdMs,
                            @Value("${nib.alerts.rules.cooldown-minutes:15}") int cooldownMinutes,
                            @Value("${nib.alerts.rules.silence-minutes:0}") int silenceMinutes,
                            @Value("${nib.alerts.email.auto-dispatch-critical:false}") boolean autoDispatchCritical) {
        this(logRepository, traceRepository, serverRepository, alertRepository, alertingService,
            new Settings(enabled, burstThreshold, windowSeconds, latencyThresholdMs, cooldownMinutes, silenceMinutes, autoDispatchCritical),
            clock);
    }

    AlertRuleService(LogEntryRepository logRepository, TransactionTraceRepository traceRepository,
                     ServerNodeRepository serverRepository, AlertEventRepository alertRepository,
                     AlertingService alertingService, Settings settings, Clock clock) {
        this.logRepository = logRepository;
        this.traceRepository = traceRepository;
        this.serverRepository = serverRepository;
        this.alertRepository = alertRepository;
        this.alertingService = alertingService;
        this.settings = settings;
        this.clock = clock;
        this.publisher = new RuleAlertPublisher(alertRepository, clock, settings.cooldownMinutes());
    }

    @Scheduled(fixedDelayString = "${nib.alerts.rules.interval-ms:60000}", initialDelayString = "${nib.alerts.rules.initial-delay-ms:30000}")
    public void evaluateScheduled() {
        if (!settings.enabled()) {
            return;
        }
        try {
            List<AlertEvent> raised = evaluate();
            if (!raised.isEmpty()) {
                log.info("Alert rules raised {} alert(s)", raised.size());
            }
        } catch (Exception e) {
            log.error("Alert rule evaluation failed", e);
        }
    }

    /** Runs every rule once and returns the alerts that were newly raised. */
    @Transactional
    public List<AlertEvent> evaluate() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<AlertEvent> raised = new ArrayList<>();
        burstRule(now, raised);
        latencyRule(now, raised);
        nodeStatusRule(now, raised);
        silenceRule(now, raised);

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

    private void burstRule(LocalDateTime now, List<AlertEvent> raised) {
        LocalDateTime since = now.minusSeconds(settings.windowSeconds());
        for (Object[] row : logRepository.countByServerSince(since, List.of(LogLevel.ERROR, LogLevel.CRITICAL))) {
            String server = (String) row[0];
            long count = ((Number) row[1]).longValue();
            if (server == null || count <= settings.burstThreshold()) {
                continue;
            }
            AlertSeverity severity = count >= 2L * settings.burstThreshold() ? AlertSeverity.CRITICAL : AlertSeverity.HIGH;
            raise(now, "BURST:" + server, severity, server, null,
                "[Error burst] " + server + ": " + count + " errors in " + settings.windowSeconds() + "s",
                count + " ERROR/CRITICAL log events on " + server + " within the last " + settings.windowSeconds()
                    + " seconds (threshold " + settings.burstThreshold() + "). Investigate the node and its downstream dependencies.",
                raised);
        }
    }

    private void latencyRule(LocalDateTime now, List<AlertEvent> raised) {
        LocalDateTime since = now.minusMinutes(Math.max(settings.cooldownMinutes(), 1));
        for (TransactionTrace trace : traceRepository.findByTotalLatencyMsGreaterThanAndStartTimeGreaterThanEqual(settings.latencyThresholdMs(), since)) {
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
            AlertSeverity severity = latency >= 2 * settings.latencyThresholdMs() ? AlertSeverity.CRITICAL : AlertSeverity.HIGH;
            raise(now, "LATENCY:" + trace.getTransactionId(), severity, server, trace.getTransactionId(),
                "[High latency] " + trace.getTransactionId() + ": " + latency + " ms",
                "End-to-end latency " + latency + " ms exceeds the " + settings.latencyThresholdMs() + " ms threshold."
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

    private void silenceRule(LocalDateTime now, List<AlertEvent> raised) {
        if (settings.silenceMinutes() <= 0) {
            return;
        }
        LocalDateTime threshold = now.minusMinutes(settings.silenceMinutes());
        for (ServerNode node : serverRepository.findAll()) {
            if ("OFFLINE".equalsIgnoreCase(node.getStatus())) {
                continue; // already covered by NODE_STATUS
            }
            // Arrival time, not log time stamps: back-filled files and node clock skew must not fake or hide silence
            LocalDateTime latest = node.getLastHeartbeat();
            if (latest == null || latest.isBefore(threshold)) {
                raise(now, "SILENCE:" + node.getName(), AlertSeverity.MEDIUM, node.getName(), null,
                    "[No telemetry] " + node.getName() + " silent for " + settings.silenceMinutes() + "+ min",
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
