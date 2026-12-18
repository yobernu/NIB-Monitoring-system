package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** FR-5 server-side CSV export, FR-4.4 audit ledger filters, assistant code / incident intents. */
class ExportAuditAndAssistantTest extends AbstractIntegrationTest {

    private String csv(MvcResult r) throws Exception {
        return new String(r.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ export

    @Test
    @DisplayName("CSV export: BOM, RFC 4180 header, masked PII, filters applied, attachment headers")
    void exportCsv() throws Exception {
        ingestPipe("2026-10-01 10:00:01 | INFO | nib-superapp-srv01 | TransferService | TX-EXP-1 | +251911223344 | 700012345678 | 10.00 | Transfer, \"quoted\" ok", true);
        ingestPipe("2026-10-01 10:00:02 | ERROR | nib-superapp-srv01 | TransferService | TX-EXP-2 | +251922334455 | 700023456789 | 20.00 | Failed for 700023456789", true);

        MvcResult r = mvc.perform(get("/api/logs/export").with(as("emeliya"))).andReturn();
        assertEquals(200, r.getResponse().getStatus());
        assertTrue(r.getResponse().getContentType().startsWith("text/csv"));
        assertTrue(r.getResponse().getHeader("Content-Disposition").contains("nib_monitor_logs.csv"));
        assertEquals("false", r.getResponse().getHeader("X-Export-Truncated"));
        assertEquals("2", r.getResponse().getHeader("X-Export-Rows"));

        String body = csv(r);
        assertTrue(body.startsWith("﻿Timestamp,Level,Source,Service,Channel,Transaction ID,Customer Info (PII),Status,Message\r\n"));
        assertFalse(body.contains("700012345678") || body.contains("+251911223344") || body.contains("700023456789"), "PII leaked: " + body);
        assertTrue(body.contains("\"Acc: 7000****5678 / Ph: +2519****3344\""));
        assertTrue(body.contains("\"Transfer, \"\"quoted\"\" ok\""), "RFC 4180 quoting");

        String errorsOnly = csv(mvc.perform(get("/api/logs/export").param("logLevel", "ERROR").with(as("emeliya"))).andReturn());
        assertTrue(errorsOnly.contains("TX-EXP-2"));
        assertFalse(errorsOnly.contains("TX-EXP-1"));
    }

    @Test
    @DisplayName("CSV export neutralises spreadsheet formulas")
    void exportEscapesFormulas() throws Exception {
        ingestPipe("2026-10-01 10:00:01 | INFO | nib-superapp-srv01 | =HYPERLINK(\"http://evil\") | TX-F-1 | - | - | - | =cmd|' /C calc'!A0", true);
        String body = csv(mvc.perform(get("/api/logs/export").with(as("emeliya"))).andReturn());
        assertTrue(body.contains("\"'=HYPERLINK(\"\"http://evil\"\")\""), body);
        assertFalse(body.contains(",\"=cmd"), "raw formula in a cell");
    }

    @Test
    void exportRequiresLogsExport() throws Exception {
        assertEquals(403, statusOf(get("/api/logs/export").with(as("taye"))));
        assertEquals(403, statusOf(get("/api/logs/export").with(as("hilwa"))));
        assertEquals(401, statusOf(get("/api/logs/export")));
        assertEquals(400, statusOf(get("/api/logs/export").param("search", "x".repeat(201)).with(as("emeliya"))));
    }

    // ------------------------------------------------------------------ audit ledger

    @Test
    @DisplayName("Audit ledger filters: operator, record id, date range; justification masked")
    void auditLedgerFilters() throws Exception {
        LogEntry a = ingestPipe("2026-10-01 10:00:01 | INFO | nib-superapp-srv01 | Svc | TX-AUD-1 | +251911223344 | 700012345678 | 1.00 | x", true);
        LogEntry b = ingestPipe("2026-10-01 10:00:02 | INFO | nib-superapp-srv01 | Svc | TX-AUD-2 | +251911223345 | 700012345679 | 1.00 | y", true);
        mvc.perform(post("/api/logs/" + a.getId() + "/unmask").with(as("hilwa")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("justification", "Dispute CR-1 for account 700012345678"))));
        mvc.perform(post("/api/logs/" + b.getId() + "/unmask").with(as("tiruwork")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("justification", "Fraud review ticket FR-77"))));

        JsonNode all = body(mvc.perform(get("/api/audit/pii").with(as("hilwa"))).andReturn());
        assertEquals(2, all.get("totalItems").asInt());
        assertFalse(all.toString().contains("700012345678"), "justification must be masked");
        assertEquals("tiruwork", all.get("auditLogs").get(0).get("operatorUsername").asText(), "newest first");

        assertEquals(1, body(mvc.perform(get("/api/audit/pii").param("operator", "HILWA").with(as("hilwa"))).andReturn()).get("totalItems").asInt());
        assertEquals(1, body(mvc.perform(get("/api/audit/pii").param("recordId", String.valueOf(b.getId())).with(as("hilwa"))).andReturn()).get("totalItems").asInt());
        String today = LocalDate.now().toString();
        assertEquals(2, body(mvc.perform(get("/api/audit/pii").param("from", today).param("to", today).with(as("hilwa"))).andReturn()).get("totalItems").asInt());
        String tomorrow = LocalDate.now().plusDays(1).toString();
        assertEquals(0, body(mvc.perform(get("/api/audit/pii").param("from", tomorrow).with(as("hilwa"))).andReturn()).get("totalItems").asInt());
        assertEquals(400, statusOf(get("/api/audit/pii").param("from", tomorrow).param("to", today).with(as("hilwa"))));
        assertEquals(400, statusOf(get("/api/audit/pii").param("from", "07/11/2026").with(as("hilwa"))));
    }

    // ------------------------------------------------------------------ assistant

    private JsonNode ask(String q) throws Exception {
        return body(mvc.perform(post("/api/chat").with(as("taye")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("query", q)))).andReturn());
    }

    @Test
    @DisplayName("Assistant explains ISO 8583 / ISO 20022 codes")
    void codeExplanations() throws Exception {
        JsonNode c51 = ask("Explain code 51");
        assertEquals("CODE_EXPLANATION", c51.get("type").asText());
        assertEquals("51", c51.get("data").get("code").asText());
        assertTrue(c51.get("reply").asText().toLowerCase().contains("insufficient funds"));

        JsonNode rjct = ask("what is RJCT?");
        assertEquals("ISO 20022 transaction status", rjct.get("data").get("scheme").asText());
        assertEquals("AC04", ask("explain reason AC04").get("data").get("code").asText());
        assertEquals("91", ask("ISO 91").get("data").get("code").asText());
        assertNotEquals("CODE_EXPLANATION", ask("what is the transaction latency?").get("type").asText());
        assertNotEquals("CODE_EXPLANATION", ask("explain code 77").get("type").asText(), "unknown code is not invented");
    }

    @Test
    @DisplayName("Support desk cannot read incidents through the assistant (ALERTS_MANAGE), but gets code help")
    void incidentsIntentRespectsRbac() throws Exception {
        JsonNode refused = ask("show open incidents");
        assertEquals("NOT_PERMITTED", refused.get("type").asText());
        assertEquals("ALERTS_MANAGE", refused.get("requiredPermission").asText());
        assertTrue(ask("help").get("reply").asText().contains("Explain code 51"));
    }
}
