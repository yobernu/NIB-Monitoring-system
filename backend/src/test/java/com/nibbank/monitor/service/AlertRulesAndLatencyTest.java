package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.entity.TransactionHop;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** FR-2.2 real hop latency and FR-6.1 threshold alert rules. */
class AlertRulesAndLatencyTest extends AbstractIntegrationTest {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    @Autowired AlertRuleService rules;
    @Autowired ServerNodeRepository serverRepo;
    @Autowired AlertingService alertingService;
    @Autowired TransactionTemplate tx;

    @BeforeEach
    void healthyNodes() {
        // Other tests leave nodes DEGRADED (CRITICAL logs); start every rule test from a healthy topology
        for (ServerNode n : serverRepo.findAll()) {
            n.setStatus("ONLINE");
            serverRepo.save(n);
        }
    }

    private void superapp(LocalDateTime at, String level, String tx, String msg) {
        ingestPipe(at.format(TS) + " | " + level + " | nib-superapp-srv01 | TransferService | " + tx
            + " | +251911000001 | 700000000001 | 10.00 | " + msg, true);
    }

    private void wso2(LocalDateTime at, String level, String tx) {
        ingest("[" + at.format(TS) + "] [" + level + "] [nib-wso2-esb01] [Mediator] <TransactionId>" + tx + "</TransactionId><Message>routed</Message>",
            "XML_BRACKETED", "nib-wso2-esb01", true);
    }

    private void t24(LocalDateTime at, String tx) {
        ingest(at.format(TS) + " [INFO] nib-t24-core01 T24Posting: " + tx + " posted", "STRUCTURED_TEXT", "nib-t24-core01", true);
    }

    private TransactionTrace trace(String txId) {
        return tx.execute(s -> {
            TransactionTrace t = traceRepo.findByTransactionId(txId).orElseThrow();
            t.getHops().size(); // initialise
            return t;
        });
    }

    private List<AlertEvent> ruleAlerts(String prefix) {
        return alertRepo.findAll().stream().filter(a -> a.getRuleKey() != null && a.getRuleKey().startsWith(prefix)).toList();
    }

    // ------------------------------------------------------------------ latency

    @Test
    @DisplayName("Hop latency is derived from log timestamps: no 45 ms default, no floors")
    void hopLatencyFromTimestamps() {
        LocalDateTime t0 = LocalDateTime.of(2026, 10, 1, 10, 0, 0);
        superapp(t0, "INFO", "TX-LAT-1", "initiated");
        superapp(t0.plusNanos(50_000_000), "INFO", "TX-LAT-1", "acknowledged");   // superapp spans 50 ms
        wso2(t0.plusNanos(120_000_000), "INFO", "TX-LAT-1");                       // +120 ms after superapp start
        t24(t0.plusNanos(900_000_000), "TX-LAT-1");                                // +780 ms after wso2 start

        TransactionTrace t = trace("TX-LAT-1");
        Map<String, Long> latency = t.getHops().stream().collect(Collectors.toMap(TransactionHop::getServerName, TransactionHop::getLatencyMs));
        assertEquals(50L, latency.get("nib-superapp-srv01"));
        assertEquals(120L, latency.get("nib-wso2-esb01"));
        assertEquals(780L, latency.get("nib-t24-core01"));
        assertEquals(900L, t.getTotalLatencyMs());
        assertEquals(t0, t.getStartTime());
        assertEquals(t0.plusNanos(900_000_000), t.getEndTime());
    }

    @Test
    @DisplayName("Out-of-order arrival still yields chronological latencies")
    void outOfOrderArrival() {
        LocalDateTime t0 = LocalDateTime.of(2026, 10, 1, 11, 0, 0);
        t24(t0.plusSeconds(2), "TX-LAT-2");
        superapp(t0, "INFO", "TX-LAT-2", "initiated");
        wso2(t0.plusSeconds(1), "INFO", "TX-LAT-2");

        TransactionTrace t = trace("TX-LAT-2");
        List<TransactionHop> ordered = t.getHops().stream().sorted(Comparator.comparing(TransactionHop::getRequestTimestamp)).toList();
        assertEquals(List.of("nib-superapp-srv01", "nib-wso2-esb01", "nib-t24-core01"), ordered.stream().map(TransactionHop::getServerName).toList());
        assertEquals(List.of(0L, 1000L, 1000L), ordered.stream().map(TransactionHop::getLatencyMs).toList());
        assertEquals(2000L, t.getTotalLatencyMs());
        assertEquals(t0, t.getStartTime());
    }

    @Test
    void singleLineTransactionHasZeroLatency() {
        superapp(LocalDateTime.of(2026, 10, 1, 12, 0), "INFO", "TX-LAT-3", "single");
        assertEquals(0L, trace("TX-LAT-3").getTotalLatencyMs());
    }

    // ------------------------------------------------------------------ rules

    @Test
    @DisplayName("Burst: > 5 errors on one server within 60 s raises exactly one alert (de-duplicated)")
    void burstRuleDeduplicates() {
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < 6; i++) {
            wso2(now.minusSeconds(i), "ERROR", "TX-BURST-" + i);
        }
        List<AlertEvent> raised = rules.evaluate();
        List<AlertEvent> bursts = ruleAlerts("BURST:");
        assertEquals(1, bursts.size());
        assertEquals("BURST:nib-wso2-esb01", bursts.get(0).getRuleKey());
        assertEquals(AlertSeverity.HIGH, bursts.get(0).getSeverity());
        assertTrue(raised.stream().anyMatch(a -> a.getRuleKey().equals("BURST:nib-wso2-esb01")));

        rules.evaluate();
        assertEquals(1, ruleAlerts("BURST:").size(), "an open burst alert must not be duplicated");
    }

    @Test
    @DisplayName("Burst: at or below the threshold nothing is raised; 2x threshold is CRITICAL")
    void burstThresholds() {
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < 5; i++) {
            superapp(now.minusSeconds(i), "ERROR", "TX-B5-" + i, "fail");
        }
        rules.evaluate();
        assertTrue(ruleAlerts("BURST:").isEmpty(), "exactly 5 errors is not a burst");

        for (int i = 0; i < 6; i++) {
            wso2(now.minusSeconds(i), "CRITICAL", "TX-B10-" + i);
            wso2(now.minusSeconds(i), "ERROR", "TX-B10E-" + i);
        }
        rules.evaluate();
        AlertEvent burst = ruleAlerts("BURST:nib-wso2-esb01").get(0);
        assertEquals(AlertSeverity.CRITICAL, burst.getSeverity());
    }

    @Test
    void oldErrorsDoNotCountAsBurst() {
        LocalDateTime old = LocalDateTime.now().minusMinutes(10);
        for (int i = 0; i < 8; i++) {
            wso2(old.minusSeconds(i), "ERROR", "TX-OLD-" + i);
        }
        rules.evaluate();
        assertTrue(ruleAlerts("BURST:").isEmpty());
    }

    @Test
    @DisplayName("Latency: a transaction slower than 3500 ms raises an alert carrying its transaction id")
    void latencyRule() {
        LocalDateTime now = LocalDateTime.now().minusSeconds(10);
        superapp(now, "INFO", "TX-SLOW-1", "initiated");
        t24(now.plusSeconds(4), "TX-SLOW-1");
        superapp(now, "INFO", "TX-FAST-1", "initiated");
        t24(now.plusSeconds(1), "TX-FAST-1");

        rules.evaluate();
        List<AlertEvent> latency = ruleAlerts("LATENCY:");
        assertEquals(1, latency.size());
        assertEquals("TX-SLOW-1", latency.get(0).getTransactionId());
        assertEquals("nib-t24-core01", latency.get(0).getServerName(), "slowest hop is attributed");
        assertTrue(latency.get(0).getTitle().contains("4000 ms"));
    }

    @Test
    @DisplayName("Node status: DEGRADED -> HIGH, OFFLINE -> CRITICAL, one alert per node")
    void nodeStatusRule() {
        ServerNode t24 = serverRepo.findByName("nib-t24-core01").orElseThrow();
        t24.setStatus("OFFLINE");
        serverRepo.save(t24);
        ServerNode wso2 = serverRepo.findByName("nib-wso2-esb01").orElseThrow();
        wso2.setStatus("DEGRADED");
        serverRepo.save(wso2);

        rules.evaluate();
        rules.evaluate();
        List<AlertEvent> node = ruleAlerts("NODE_STATUS:");
        assertEquals(2, node.size());
        assertEquals(AlertSeverity.CRITICAL, node.stream().filter(a -> a.getServerName().equals("nib-t24-core01")).findFirst().orElseThrow().getSeverity());
        assertEquals(AlertSeverity.HIGH, node.stream().filter(a -> a.getServerName().equals("nib-wso2-esb01")).findFirst().orElseThrow().getSeverity());
    }

    @Test
    @DisplayName("Cooldown: after acknowledgement the same rule does not fire again within the cooldown")
    void cooldownAfterAcknowledge() {
        ServerNode t24 = serverRepo.findByName("nib-t24-core01").orElseThrow();
        t24.setStatus("OFFLINE");
        serverRepo.save(t24);
        rules.evaluate();
        AlertEvent first = ruleAlerts("NODE_STATUS:nib-t24-core01").get(0);
        alertingService.acknowledgeAlert(first.getId(), "emeliya");
        rules.evaluate();
        assertEquals(1, ruleAlerts("NODE_STATUS:nib-t24-core01").size());
    }

    @Test
    @DisplayName("Silence rule (opt-in): a node without recent telemetry raises a MEDIUM alert")
    void silenceRule() {
        AlertRuleService withSilence = new AlertRuleService(logRepo, traceRepo, serverRepo, alertRepo, alertingService,
            new AlertRuleService.Settings(true, 5, 60, 3500, 15, 5, false), Clock.systemDefaultZone());
        superapp(LocalDateTime.now(), "INFO", "TX-ALIVE", "recent");
        var wso2 = serverRepo.findByName("nib-wso2-esb01").orElseThrow();
        wso2.setLastHeartbeat(LocalDateTime.now().minusHours(1)); // nothing arrived for an hour (arrival time, not log time)
        serverRepo.save(wso2);
        withSilence.evaluate();
        List<AlertEvent> silent = ruleAlerts("SILENCE:");
        assertTrue(silent.stream().noneMatch(a -> a.getServerName().equals("nib-superapp-srv01")), "active node must not be reported");
        assertTrue(silent.stream().anyMatch(a -> a.getServerName().equals("nib-wso2-esb01")));
        assertTrue(silent.stream().allMatch(a -> a.getSeverity() == AlertSeverity.MEDIUM));
    }

    @Test
    @DisplayName("Rule alerts never contain customer PII")
    void ruleAlertsAreMasked() {
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < 6; i++) {
            superapp(now.minusSeconds(i), "ERROR", "TX-PIIB-" + i, "Debit 700012345678 failed");
        }
        rules.evaluate();
        alertRepo.findAll().forEach(a -> assertFalse(String.valueOf(a.getDescription()).contains("700012345678")));
    }
}
