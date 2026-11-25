package com.nibbank.monitor.acceptance;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * Automated walkthrough of the RAD use cases UC-01 … UC-06 with the RAD personas (operator emeliya,
 * auditor hilwa, support taye, admin). This is the regression baseline for docs/UAT_PLAN.md; the manual
 * UAT with bank staff remains the formal sign-off.
 */
class UseCaseAcceptanceTest extends AbstractIntegrationTest {

    private static final String SUPERAPP = "2026-10-01 10:15:30.000 | INFO | nib-superapp-srv01 | TransferService | TX-UC-1 | +251911223344 | 700012345678 | 2500.00 | Interbank transfer initiated";
    private static final String WSO2 = "[2026-10-01 10:15:30.250] [INFO] [nib-wso2-esb01] [MediatorService] <TransactionId>TX-UC-1</TransactionId><Message>Mediating interbank transfer to EthSwitch IPS</Message>";
    private static final String IPS = "[2026-10-01 10:15:31.100] [CRITICAL] [nib-ethswitch-gw01] [IpsProtocolHandler] <TransactionId>TX-UC-1</TransactionId><ResponseCode>96</ResponseCode><Message>National switch link dropped</Message>";

    private void seedFailedTransfer() {
        ingestPipe(SUPERAPP, true);
        ingest(WSO2, "XML_BRACKETED", "nib-wso2-esb01", true);
        ingest(IPS, "XML_BRACKETED", "nib-ethswitch-gw01", true);
    }

    private JsonNode chat(String user, String query) throws Exception {
        return body(mvc.perform(post("/api/chat").with(as(user)).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("query", query)))).andReturn());
    }

    @Test
    @DisplayName("UC-01 Operator triages an interbank transaction end to end (hops, latency, failure point)")
    void uc01TransactionTriage() throws Exception {
        seedFailedTransfer();
        JsonNode list = body(mvc.perform(get("/api/transactions").param("search", "TX-UC-1").with(as("emeliya"))).andReturn());
        assertEquals(1, list.get("totalItems").asInt());

        JsonNode trace = body(mvc.perform(get("/api/transactions/TX-UC-1").with(as("emeliya"))).andReturn());
        assertEquals("FAILED", trace.get("status").asText());
        assertEquals(3, trace.get("hops").size());
        assertEquals(1100, trace.get("totalLatencyMs").asLong(), "latency from real log timestamps");
        assertTrue(trace.get("failureReason").asText().contains("switch link dropped"));

        JsonNode logs = body(mvc.perform(get("/api/transactions/TX-UC-1/logs").with(as("emeliya"))).andReturn());
        assertEquals(3, logs.size());
        assertEquals("7000****5678", logs.get(0).get("accountNumber").asText(), "PII stays masked during triage");
    }

    @Test
    @DisplayName("UC-02 Auditor unmasks PII for a dispute with a justification; the access is in the audit ledger")
    void uc02AuditedUnmask() throws Exception {
        seedFailedTransfer();
        long logId = logRepo.findByTransactionIdOrderByTimestampAsc("TX-UC-1").get(0).getId();
        String justification = "Customer dispute CR-2026-0042, call recorded";

        assertEquals(403, statusOf(post("/api/logs/" + logId + "/unmask").with(as("taye")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("justification", justification)))), "support desk may not unmask");
        assertEquals(400, statusOf(post("/api/logs/" + logId + "/unmask").with(as("hilwa")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("justification", " ")))), "justification is mandatory");

        JsonNode plain = body(mvc.perform(post("/api/logs/" + logId + "/unmask").with(as("hilwa")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("justification", justification)))).andReturn());
        assertEquals("700012345678", plain.get("accountNumber").asText());

        JsonNode ledger = body(mvc.perform(get("/api/audit/pii").param("operator", "hilwa").with(as("hilwa"))).andReturn());
        assertEquals(1, ledger.get("totalItems").asInt());
        assertEquals(logId, ledger.get("auditLogs").get(0).get("recordId").asLong());
        assertEquals(403, statusOf(get("/api/audit/pii").with(as("emeliya"))), "operators cannot read the ledger");
    }

    @Test
    @DisplayName("UC-03 Operator uploads a log file; it is ingested asynchronously, attributed to its node, never twice")
    void uc03Upload() throws Exception {
        String content = SUPERAPP + "\n   at System.Net.Http.HttpClient.SendAsync()\n"
            + "2026-10-01 10:15:30.5000|20101|DEBUG|Microsoft.EntityFrameworkCore.Database.Command|Executed DbCommand (3ms)\n";
        MockMultipartFile file = new MockMultipartFile("file", "superapp-2026-10-01.log", "text/plain", content.getBytes(StandardCharsets.UTF_8));
        JsonNode job = uploadAndWait(file, "nib-superapp-srv01", "emeliya");
        assertEquals("COMPLETED", job.get("status").asText());
        assertEquals(1, job.get("ingestedCount").asInt());
        assertEquals(1, job.get("filteredCount").asInt(), "infrastructure noise filtered (FR-1.4)");
        assertEquals(409, statusOf(multipart("/api/logs/upload").file(file).param("serverName", "nib-superapp-srv01").with(as("emeliya"))));
        assertEquals(403, statusOf(multipart("/api/logs/upload").file(file).with(as("taye"))), "support cannot upload");
    }

    @Test
    @DisplayName("UC-04 Operator acknowledges an alert, escalates it to an incident and gets an honest e-mail result")
    void uc04AlertTriage() throws Exception {
        seedFailedTransfer();
        JsonNode alerts = body(mvc.perform(get("/api/alerts").with(as("emeliya"))).andReturn());
        JsonNode critical = alerts.get("alerts").get(0);
        assertEquals("CRITICAL", critical.get("severity").asText());
        long alertId = critical.get("id").asLong();

        JsonNode mail = body(mvc.perform(post("/api/alerts/" + alertId + "/dispatch-email").with(as("emeliya"))).andReturn());
        assertFalse(mail.get("dispatched").asBoolean(), "e-mail is disabled in this environment and must say so");

        JsonNode incident = body(mvc.perform(post("/api/incidents").with(as("emeliya")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("serverName", "nib-ethswitch-gw01", "summary", "EthSwitch link drops", "severity", "CRITICAL",
                "alertId", alertId, "transactionId", "TX-UC-1")))).andReturn());
        assertEquals("OPEN", incident.get("status").asText());
        assertEquals(200, statusOf(put("/api/incidents/" + incident.get("id").asLong() + "/status").with(as("emeliya"))
            .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("status", "RESOLVED")))));
        JsonNode escalated = body(mvc.perform(get("/api/alerts").with(as("emeliya"))).andReturn()).get("alerts").get(0);
        assertTrue(escalated.get("acknowledged").asBoolean());
        assertEquals(incident.get("id").asLong(), escalated.get("incidentId").asLong());
        assertEquals(403, statusOf(post("/api/alerts/" + alertId + "/acknowledge").with(as("taye"))));
    }

    @Test
    @DisplayName("UC-05 Support desk asks the rule-based assistant about a transaction and a response code")
    void uc05Assistant() throws Exception {
        seedFailedTransfer();
        JsonNode trace = chat("taye", "What happened to transaction TX-UC-1?");
        assertEquals("TRANSACTION_TRACE", trace.get("type").asText());
        assertFalse(trace.toString().contains("700012345678"), "assistant output is masked");

        JsonNode code = chat("taye", "explain code 96");
        assertEquals("CODE_EXPLANATION", code.get("type").asText());
        assertEquals(403, statusOf(post("/api/chat").with(as("hilwa")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("query", "help")))), "auditor role has no assistant access");
    }

    @Test
    @DisplayName("UC-06 Operator exports filtered telemetry to CSV (masked, audited); support cannot export")
    void uc06CsvExport() throws Exception {
        seedFailedTransfer();
        var res = mvc.perform(get("/api/logs/export").param("logLevel", "CRITICAL").with(as("emeliya"))).andReturn().getResponse();
        assertEquals(200, res.getStatus());
        String csv = new String(res.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertTrue(csv.startsWith("﻿Timestamp,Level,"));
        assertTrue(csv.contains("TX-UC-1"));
        assertEquals(2, csv.split("\r\n").length, "header + the one CRITICAL line");
        assertFalse(csv.contains("700012345678"));
        assertEquals(403, statusOf(get("/api/logs/export").with(as("taye"))));
    }
}
