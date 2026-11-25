package com.nibbank.monitor.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Production alerting semantics: a 15-minute live window, back-fill summaries and node auto-recovery. */
@TestPropertySource(properties = "nib.alerts.live-window-minutes=15")
class LiveAndBackfillAlertingTest extends AbstractIntegrationTest {

    @Autowired ServerNodeRepository nodes;
    @Autowired Clock clock;

    @Autowired org.springframework.transaction.support.TransactionTemplate tx;

    /** Runs a recovery pass with another clock, in a transaction as the scheduled bean does. */
    private int recover(ServerNodeRepository repo, Clock at) {
        Integer n = tx.execute(s -> new NodeStatusService(repo, at, 30, tx).recover());
        return n == null ? -1 : n;
    }

    @AfterEach
    void resetNode() {
        ServerNode n = nodes.findByName("nib-superapp-srv01").orElseThrow();
        n.setStatus("ONLINE");
        n.setStatusSource("MANUAL");
        n.setLastLiveCriticalAt(null);
        nodes.save(n);
    }

    @Test
    @DisplayName("An uploaded file of old errors raises one BACKFILL summary, no per-entry alerts, and leaves the node ONLINE")
    void backfilledUpload() throws Exception {
        String content = String.join("\n",
            "2026-10-01 10:00:01.000 | ERROR | nib-superapp-srv01 | TransferService | TX-BF-1 | - | - | 10.00 | failed one",
            "2026-10-01 10:00:02.000 | CRITICAL | nib-superapp-srv01 | TransferService | TX-BF-2 | - | - | 10.00 | failed two",
            "2026-10-01 10:00:03.000 | INFO | nib-superapp-srv01 | TransferService | TX-BF-3 | - | - | 10.00 | fine");
        JsonNode job = uploadAndWait(new MockMultipartFile("file", "old.log", "text/plain", content.getBytes(StandardCharsets.UTF_8)),
            "nib-superapp-srv01", "emeliya");
        assertEquals("COMPLETED", job.get("status").asText());

        List<AlertEvent> alerts = alertRepo.findAll();
        assertEquals(1, alerts.size(), "one summary, not one alert per entry");
        assertEquals("BACKFILL:" + job.get("id").asLong(), alerts.get(0).getRuleKey());
        assertTrue(alerts.get(0).getTitle().contains("2 ERROR/CRITICAL entries"));
        assertEquals("ONLINE", nodes.findByName("nib-superapp-srv01").orElseThrow().getStatus(), "old CRITICAL entries do not degrade");
    }

    @Test
    @DisplayName("A live CRITICAL degrades the node (AUTO); it recovers after the quiet period, a manual status never does")
    void autoDegradeAndRecovery() {
        String now = LocalDateTime.now(clock).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"));
        ingestPipe(now + " | CRITICAL | nib-superapp-srv01 | TransferService | TX-LIVE-C | - | - | 10.00 | core unreachable", true);
        ServerNode degraded = nodes.findByName("nib-superapp-srv01").orElseThrow();
        assertEquals("DEGRADED", degraded.getStatus());
        assertEquals("AUTO", degraded.getStatusSource());
        assertEquals(1, alertRepo.count());

        // Other test classes share the in-memory database, so assertions are about this node only
        recover(nodes, clock);
        assertEquals("DEGRADED", nodes.findByName("nib-superapp-srv01").orElseThrow().getStatus(), "still within the quiet period");
        assertTrue(recover(nodes, Clock.offset(clock, Duration.ofMinutes(31))) >= 1);
        assertEquals("ONLINE", nodes.findByName("nib-superapp-srv01").orElseThrow().getStatus());

        ServerNode manual = nodes.findByName("nib-superapp-srv01").orElseThrow();
        manual.setStatus("DEGRADED");
        manual.setStatusSource("MANUAL");
        nodes.save(manual);
        recover(nodes, Clock.offset(clock, Duration.ofDays(1)));
        assertEquals("DEGRADED", nodes.findByName("nib-superapp-srv01").orElseThrow().getStatus(), "an operator's status stays");
    }
}
