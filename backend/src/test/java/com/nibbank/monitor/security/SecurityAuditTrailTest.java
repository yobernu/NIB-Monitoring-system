package com.nibbank.monitor.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import com.nibbank.monitor.support.AuditLogCapture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * Security review automation (SDD §8): every security-relevant action writes a SECURITY_AUDIT event naming the
 * actor, and no audit event carries customer account or phone numbers.
 */
class SecurityAuditTrailTest extends AbstractIntegrationTest {

    private static final String ACCOUNT = "700012345678";
    private static final String PHONE = "+251911223344";

    private void call(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, String user, Object body) throws Exception {
        if (body != null) {
            req = req.contentType(MediaType.APPLICATION_JSON).content(json(body));
        }
        mvc.perform(req.with(as(user))).andReturn();
    }

    @Test
    @DisplayName("Authentication, PII access, data egress, ingestion and administration are all audited with the actor")
    void everySecurityRelevantActionIsAudited() throws Exception {
        LogEntry line = ingestPipe("2026-10-01 10:00:00.000 | ERROR | nib-superapp-srv01 | TransferService | TX-AUD-1 | " + PHONE + " | "
            + ACCOUNT + " | 10.00 | Debit failed", true);
        long alertId = alertRepo.findAll().get(0).getId();

        try (AuditLogCapture audit = AuditLogCapture.start()) {
            login("emeliya", "NibOperator2026!");
            assertEquals(401, mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("username", "emeliya", "password", "wrong-password")))).andReturn().getResponse().getStatus());
            call(post("/api/logs/" + line.getId() + "/unmask"), "hilwa", Map.of("justification", "Dispute CR-77 investigation"));
            mvc.perform(get("/api/logs/export").param("search", ACCOUNT).with(as("emeliya"))).andReturn();
            mvc.perform(get("/api/transactions").param("search", PHONE).with(as("taye"))).andReturn();
            mvc.perform(multipart("/api/logs/upload").file(new MockMultipartFile("file", "a.log", "text/plain",
                "2026-10-01 10:00:01.000 | INFO | nib-superapp-srv01 | Svc | TX-AUD-2 | - | - | - | ok".getBytes(StandardCharsets.UTF_8)))
                .param("serverName", "nib-superapp-srv01").with(as("emeliya"))).andReturn();
            call(post("/api/users"), "tiruwork", Map.of("username", uniqueName("aud"), "password", "Temporary#Pass2026", "fullName", "Audit Hire",
                "email", uniqueName("aud") + "@nibbank.et", "roles", List.of("ROLE_SUPPORT")));
            call(post("/api/roles"), "tiruwork", Map.of("name", uniqueName("AUD").toUpperCase(), "description", "QA", "permissions", List.of("LOGS_VIEW")));
            call(post("/api/servers/nib-t24-core01/status"), "emeliya", Map.of("status", "OFFLINE"));
            call(post("/api/servers/nib-t24-core01/status"), "emeliya", Map.of("status", "ONLINE"));
            call(post("/api/alerts/" + alertId + "/acknowledge"), "emeliya", null);
            call(post("/api/alerts/" + alertId + "/dispatch-email"), "emeliya", null);
            JsonNode incident = body(mvc.perform(post("/api/incidents").with(as("emeliya")).contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("serverName", "nib-superapp-srv01", "summary", "Debit failures")))).andReturn());
            call(put("/api/incidents/" + incident.get("id").asLong() + "/status"), "emeliya", Map.of("status", "INVESTIGATING"));
            call(post("/api/incidents/" + incident.get("id").asLong() + "/notes"), "emeliya", Map.of("note", "Checked the ledger"));

            Map<String, String> expected = Map.ofEntries(
                Map.entry("LOGIN_SUCCESS", "user=emeliya"),
                Map.entry("LOGIN_FAILED", "user=emeliya"),
                Map.entry("PII_ACCESS", "user=hilwa"),
                Map.entry("LOGS_EXPORTED", "user=emeliya"),
                Map.entry("LOG_UPLOAD_QUEUED", "user=emeliya"),
                Map.entry("USER_CREATED", "by=tiruwork"),
                Map.entry("ROLE_CREATED", "by=tiruwork"),
                Map.entry("SERVER_STATUS_OVERRIDDEN", "by=emeliya"),
                Map.entry("ALERT_ACKNOWLEDGED", "by=emeliya"),
                Map.entry("ALERT_EMAIL_DISPATCH", "by=emeliya"),
                Map.entry("INCIDENT_CREATED", "by=emeliya"),
                Map.entry("INCIDENT_STATUS", "by=emeliya"),
                Map.entry("INCIDENT_NOTE_ADDED", "by=emeliya"));
            expected.forEach((event, actor) -> {
                String message = audit.event(event).orElseThrow(() -> new AssertionError("missing audit event " + event + " in " + audit.messages()));
                assertTrue(message.contains(actor), event + " must name the actor: " + message);
            });
            assertTrue(audit.event("SERVER_STATUS_OVERRIDDEN").orElseThrow().contains("ONLINE->OFFLINE"));
            // Searching by a customer identifier is itself a PII access: both search boxes record it (masked)
            assertTrue(audit.messages().stream().anyMatch(m -> m.startsWith("PII_LOOKUP user=emeliya")), audit.messages().toString());
            assertTrue(audit.messages().stream().anyMatch(m -> m.startsWith("PII_LOOKUP user=taye scope=TRANSACTIONS")), audit.messages().toString());

            for (String message : audit.messages()) {
                assertFalse(message.contains(ACCOUNT) || message.contains(PHONE) || message.contains("911223344"),
                    "customer data in the audit log: " + message);
            }
        }
    }
}
