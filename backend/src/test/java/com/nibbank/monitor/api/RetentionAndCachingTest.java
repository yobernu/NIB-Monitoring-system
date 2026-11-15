package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Opt-in data retention (never touching audit/incident data) and the dashboard statistics cache. */
@TestPropertySource(properties = {
    "nib.retention.enabled=true",
    "nib.retention.logs-days=90",
    "nib.retention.traces-days=90",
    "nib.retention.alerts-days=30",
    "nib.retention.batch-size=100",
    "nib.cache.stats-ttl=60s",
    "nib.logs.count-cap=2",
    "spring.datasource.url=jdbc:h2:mem:retention;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;IGNORECASE=TRUE;NON_KEYWORDS=TIMESTAMP,USER,VALUE"
})
class RetentionAndCachingTest extends AbstractIntegrationTest {

    private static final String OLD = "2025-01-10 10:00:00.000";

    private LogEntry pipe(String ts, String level, String txId, String msg) {
        return ingestPipe(ts + " | " + level + " | nib-superapp-srv01 | Svc | " + txId + " | +251911223344 | 700012345678 | 1.00 | " + msg, true);
    }

    private AlertEvent alert(LocalDateTime createdAt, boolean acknowledged, Long incidentId) {
        AlertEvent a = alertRepo.save(new AlertEvent("t", "d", AlertSeverity.HIGH, "nib-superapp-srv01", "Svc", null, null));
        jdbc.update("UPDATE alerts SET created_at = ?, acknowledged = ?, incident_id = ? WHERE id = ?",
            createdAt, acknowledged, incidentId, a.getId());
        return a;
    }

    @Test
    @DisplayName("Purge removes only expired logs, traces/hops and acknowledged, un-escalated alerts")
    void purgeRespectsPolicy() throws Exception {
        String recent = LocalDateTime.now().minusDays(1).withNano(0).toString().replace('T', ' ') + ".000";
        pipe(OLD, "INFO", "TX-OLD-1", "old line");
        pipe(OLD, "INFO", "TX-OLD-1", "old line 2");
        pipe(recent, "INFO", "TX-NEW-1", "recent line");
        alertRepo.deleteAllInBatch(); // keep only the alerts crafted below
        AlertEvent expiredAcked = alert(LocalDateTime.now().minusDays(60), true, null);
        AlertEvent expiredOpen = alert(LocalDateTime.now().minusDays(60), false, null);
        AlertEvent expiredEscalated = alert(LocalDateTime.now().minusDays(60), true, 4242L);
        AlertEvent freshAcked = alert(LocalDateTime.now().minusDays(1), true, null);
        jdbc.update("INSERT INTO pii_audit_logs (operator_username, action, record_id, resource_type, masked_data, justification, client_ip, timestamp) "
            + "VALUES ('hilwa', 'UNMASK', 1, 'LOG_ENTRY', 'x', 'old audit entry', '10.0.0.1', ?)", LocalDateTime.now().minusYears(3));

        // Watcher archives (raw log copies) follow the log retention period
        java.nio.file.Path processed = java.nio.file.Files.createDirectories(java.nio.file.Paths.get("./test-watch/incoming/processed"));
        java.nio.file.Path oldArchive = java.nio.file.Files.writeString(processed.resolve("old_archive.log"), "x");
        java.nio.file.Path freshArchive = java.nio.file.Files.writeString(processed.resolve("fresh_archive.log"), "y");
        java.nio.file.Files.setLastModifiedTime(oldArchive, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() - 200L * 86_400_000));

        JsonNode run = body(mvc.perform(post("/api/admin/retention/run").with(as("admin"))).andReturn());
        assertEquals(1, run.get("filesDeleted").asInt());
        assertFalse(java.nio.file.Files.exists(oldArchive));
        assertTrue(java.nio.file.Files.exists(freshArchive));
        java.nio.file.Files.deleteIfExists(freshArchive);
        assertEquals(2, run.get("logsDeleted").asInt());
        assertEquals(1, run.get("tracesDeleted").asInt());
        assertEquals(1, run.get("hopsDeleted").asInt());
        assertEquals(1, run.get("alertsDeleted").asInt());
        assertEquals("admin", run.get("triggeredBy").asText());

        assertEquals(Set.of("TX-NEW-1"), logRepo.findAll().stream().map(LogEntry::getTransactionId).collect(Collectors.toSet()));
        assertTrue(traceRepo.findByTransactionId("TX-OLD-1").isEmpty());
        assertTrue(traceRepo.findByTransactionId("TX-NEW-1").isPresent());
        Set<Long> alertIds = alertRepo.findAll().stream().map(AlertEvent::getId).collect(Collectors.toSet());
        assertFalse(alertIds.contains(expiredAcked.getId()));
        assertTrue(alertIds.containsAll(Set.of(expiredOpen.getId(), expiredEscalated.getId(), freshAcked.getId())));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM pii_audit_logs", Integer.class), "audit ledger is never purged");

        JsonNode policy = body(mvc.perform(get("/api/admin/retention").with(as("admin"))).andReturn());
        assertTrue(policy.get("enabled").asBoolean());
        assertEquals(90, policy.get("logsDays").asInt());
        assertEquals(2, policy.get("lastRun").get("logsDeleted").asInt());
        assertTrue(policy.get("neverPurged").toString().contains("pii_audit_logs"));
    }

    @Test
    void retentionIsAdminOnly() throws Exception {
        assertEquals(403, statusOf(post("/api/admin/retention/run").with(as("emeliya"))));
        assertEquals(403, statusOf(get("/api/admin/retention").with(as("hilwa"))));
        assertEquals(401, statusOf(post("/api/admin/retention/run")));
    }

    @Test
    @DisplayName("Totals are exact up to nib.logs.count-cap, then reported as a lower bound (totalCapped)")
    void totalsAreCapped() throws Exception {
        for (int i = 1; i <= 4; i++) {
            pipe("2026-10-01 10:00:0" + i + ".000", "INFO", "TX-CAP-" + i, "line " + i);
        }
        JsonNode firstPage = body(mvc.perform(get("/api/logs?size=1").with(as("emeliya"))).andReturn());
        assertEquals(1, firstPage.get("logs").size());
        assertEquals(2, firstPage.get("totalItems").asInt());
        assertTrue(firstPage.get("totalCapped").asBoolean());
        JsonNode narrow = body(mvc.perform(get("/api/logs?size=5&searchIn=TRANSACTION&search=TX-CAP-1").with(as("emeliya"))).andReturn());
        assertEquals(1, narrow.get("totalItems").asInt());
        assertFalse(narrow.get("totalCapped").asBoolean());
    }

    @Test
    @DisplayName("Dashboard statistics are served from a short-lived cache shared by all viewers")
    void statsAreCached() throws Exception {
        long first = body(mvc.perform(get("/api/logs/stats").with(as("emeliya"))).andReturn()).get("totalLogs").asLong();
        pipe("2026-10-01 10:00:00.000", "INFO", "TX-CACHE-1", "new line");
        long second = body(mvc.perform(get("/api/logs/stats").with(as("taye"))).andReturn()).get("totalLogs").asLong();
        assertEquals(first, second, "second viewer inside the TTL must get the cached aggregate");
    }
}
