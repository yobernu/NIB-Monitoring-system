package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.PiiAuditLog;
import com.nibbank.monitor.repository.PiiAuditLogRepository;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** FR-4: masking everywhere, audited justification-gated unmasking, append-only audit ledger. */
class PiiProtectionTest extends AbstractIntegrationTest {

    @Autowired EntityManager entityManager;
    @Autowired TransactionTemplate tx;

    private LogEntry withPii;
    private LogEntry withoutPii;

    @BeforeEach
    void seed() {
        withPii = ingestPipe("2026-10-01 10:00:01.000 | ERROR | nib-superapp-srv01 | TransferService | TX-PII-1 | +251911223344 | 700012345678 | 100.00 | Transfer to 700098765432 failed for +251922000111 | PostingException: account 700012345678 blocked", true);
        withoutPii = ingestPipe("2026-10-01 10:00:02.000 | INFO | nib-superapp-srv01 | HealthCheck | heartbeat ok", true);
    }

    private MvcResult unmask(Long id, String user, Object body) throws Exception {
        return mvc.perform(post("/api/logs/" + id + "/unmask").with(as(user))
            .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    @Test
    @DisplayName("Auditor unmasks with a justification: plaintext returned and an audit row written")
    void auditedUnmask() throws Exception {
        MvcResult res = unmask(withPii.getId(), "hilwa", Map.of("justification", "  Dispute ticket CR-88219 customer claim  "));
        assertEquals(200, res.getResponse().getStatus());
        JsonNode b = body(res);
        assertEquals("+251911223344", b.get("phoneNumber").asText());
        assertEquals("700012345678", b.get("accountNumber").asText());
        assertEquals("TX-PII-1", b.get("transactionId").asText());

        assertEquals(1, piiAuditRepo.count());
        PiiAuditLog audit = piiAuditRepo.findById(Long.valueOf(b.get("auditId").asText())).orElseThrow();
        assertEquals("hilwa", audit.getOperatorUsername());
        assertEquals("Dispute ticket CR-88219 customer claim", audit.getJustification(), "justification stored trimmed");
        assertEquals(withPii.getId(), audit.getRecordId());
        assertNotNull(audit.getClientIp());
        assertFalse(audit.getMaskedData().contains("700012345678"), "audit summary must itself be masked");
    }

    @Test
    @DisplayName("FR-4.3: missing, blank, too-short or too-long justification is rejected and nothing is audited")
    void justificationRequired() throws Exception {
        assertEquals(400, unmask(withPii.getId(), "hilwa", Map.of()).getResponse().getStatus());
        assertEquals(400, unmask(withPii.getId(), "hilwa", Map.of("justification", "")).getResponse().getStatus());
        assertEquals(400, unmask(withPii.getId(), "hilwa", Map.of("justification", "   short   ")).getResponse().getStatus());
        assertEquals(400, unmask(withPii.getId(), "hilwa", Map.of("justification", "x".repeat(501))).getResponse().getStatus());
        assertEquals(400, statusOf(post("/api/logs/" + withPii.getId() + "/unmask").with(as("hilwa"))));
        assertEquals(0, piiAuditRepo.count());
    }

    @Test
    void unmaskEdgeCases() throws Exception {
        assertEquals(404, unmask(999_999L, "hilwa", Map.of("justification", "Dispute ticket CR-1")).getResponse().getStatus());
        MvcResult none = unmask(withoutPii.getId(), "hilwa", Map.of("justification", "Dispute ticket CR-1"));
        assertEquals(422, none.getResponse().getStatus(), "no fabricated PII for records without PII");
        assertEquals(0, piiAuditRepo.count());
    }

    @Test
    @DisplayName("FR-4.2: only PII_DECRYPT holders (admin, auditor) may unmask")
    void unmaskRequiresPermission() throws Exception {
        assertEquals(403, unmask(withPii.getId(), "emeliya", Map.of("justification", "Dispute ticket CR-1")).getResponse().getStatus());
        assertEquals(403, unmask(withPii.getId(), "taye", Map.of("justification", "Dispute ticket CR-1")).getResponse().getStatus());
        assertEquals(200, unmask(withPii.getId(), "tiruwork", Map.of("justification", "Dispute ticket CR-1")).getResponse().getStatus());
    }

    @Test
    @DisplayName("FR-4.4: audit ledger is readable by PII_DECRYPT holders only")
    void auditLedgerAccess() throws Exception {
        unmask(withPii.getId(), "hilwa", Map.of("justification", "Dispute ticket CR-88219"));
        JsonNode ledger = body(mvc.perform(get("/api/audit/pii").with(as("hilwa"))).andReturn());
        assertEquals(1, ledger.get("totalItems").asInt());
        assertEquals(403, statusOf(get("/api/audit/pii").with(as("emeliya"))));
        assertEquals(403, statusOf(get("/api/audit/pii").with(as("taye"))));
        assertEquals(400, statusOf(get("/api/audit/pii?size=1000").with(as("hilwa"))));
    }

    @Test
    @DisplayName("Audit ledger is append-only: repository exposes no update/delete and the entity is immutable")
    void auditLedgerIsAppendOnly() throws Exception {
        boolean hasDelete = Arrays.stream(PiiAuditLogRepository.class.getMethods())
            .map(Method::getName)
            .anyMatch(n -> n.startsWith("delete") || n.startsWith("update") || n.startsWith("saveAll"));
        assertFalse(hasDelete, "PiiAuditLogRepository must not expose delete/update operations");

        JsonNode b = body(unmask(withPii.getId(), "hilwa", Map.of("justification", "Dispute ticket CR-88219")));
        Long auditId = Long.valueOf(b.get("auditId").asText());

        tx.executeWithoutResult(s -> {
            PiiAuditLog managed = entityManager.find(PiiAuditLog.class, auditId);
            managed.setJustification("tampered");
            managed.setOperatorUsername("someone-else");
        });
        PiiAuditLog reloaded = tx.execute(s -> entityManager.find(PiiAuditLog.class, auditId));
        assertEquals("Dispute ticket CR-88219", reloaded.getJustification());
        assertEquals("hilwa", reloaded.getOperatorUsername());
    }

    @Test
    @DisplayName("PII embedded in free text (message, raw line, exception) is masked in /api/logs")
    void freeTextIsMasked() throws Exception {
        String raw = mvc.perform(get("/api/logs/" + withPii.getId()).with(as("taye"))).andReturn().getResponse().getContentAsString();
        for (String secret : new String[]{"+251911223344", "700012345678", "700098765432", "+251922000111"}) {
            assertFalse(raw.contains(secret), "plaintext " + secret + " leaked: " + raw);
        }
        assertTrue(raw.contains("TX-PII-1"), "non-PII identifiers must remain visible");
    }

    @Test
    @DisplayName("Alerts created from logs never store or return customer PII")
    void alertsAreMasked() throws Exception {
        assertFalse(alertRepo.findAll().get(0).getDescription().contains("700012345678"), "PII persisted in alert");
        String raw = mvc.perform(get("/api/alerts").with(as("emeliya"))).andReturn().getResponse().getContentAsString();
        assertFalse(raw.contains("700012345678") || raw.contains("+251911223344"), raw);
    }

    @Test
    @DisplayName("Chatbot replies and payloads are masked; chatbot requires CHAT_ACCESS")
    void chatbotIsMasked() throws Exception {
        String raw = mvc.perform(post("/api/chat").with(as("taye")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("query", "trace TX-PII-1")))).andReturn().getResponse().getContentAsString();
        assertTrue(raw.contains("TX-PII-1"));
        assertFalse(raw.contains("700012345678") || raw.contains("+251911223344") || raw.contains("700098765432"), raw);

        String errors = mvc.perform(post("/api/chat").with(as("taye")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("query", "show recent errors")))).andReturn().getResponse().getContentAsString();
        assertFalse(errors.contains("700012345678") || errors.contains("+251922000111"), errors);

        assertEquals(403, statusOf(post("/api/chat").with(as("hilwa")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("query", "help")))));
    }
}
