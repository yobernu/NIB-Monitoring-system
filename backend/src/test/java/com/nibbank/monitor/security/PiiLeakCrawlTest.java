package com.nibbank.monitor.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Security review automation (Phase 5): seeds customer identifiers into every kind of record, then crawls
 * the read API as an administrator (who can see everything except unmasked PII) and greps each response.
 * The audited unmask endpoint is the only place plaintext may appear.
 */
class PiiLeakCrawlTest extends AbstractIntegrationTest {

    private static final String ACCOUNT = "700012345678";
    private static final String PHONE_INTL = "+251911223344";
    private static final String PHONE_LOCAL = "0922334455";
    private static final String CREDITOR = "700098765432";

    @Test
    @DisplayName("No raw account or phone number in any list, detail, export, assistant or audit response")
    void noPlaintextPiiAnywhere() throws Exception {
        LogEntry ok = ingestPipe("2026-10-01 10:00:00.000 | INFO | nib-superapp-srv01 | TransferService | TX-LEAK-1 | " + PHONE_INTL + " | "
            + ACCOUNT + " | 10.00 | Transfer to " + CREDITOR + " requested by " + PHONE_LOCAL, true);
        ingestPipe("2026-10-01 10:00:01.000 | ERROR | nib-superapp-srv01 | TransferService | TX-LEAK-1 | " + PHONE_INTL + " | "
            + ACCOUNT + " | 10.00 | Debit of " + ACCOUNT + " failed | IllegalStateException: account " + ACCOUNT + " blocked", true);
        ingest("[2026-10-01 10:00:02.000] [INFO] [nib-wso2-esb01] [Med] <TransactionId>TX-LEAK-1</TransactionId><PhoneNumber>" + PHONE_INTL
            + "</PhoneNumber><SenderAccount>" + ACCOUNT + "</SenderAccount><Message>Routed for " + PHONE_LOCAL + "</Message>", "XML_BRACKETED", "nib-wso2-esb01", true);
        long alertId = alertRepo.findAll().get(0).getId();
        JsonNode incident = body(mvc.perform(post("/api/incidents").with(as("emeliya")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("serverName", "nib-superapp-srv01", "summary", "Customer " + PHONE_INTL + " cannot pay from " + ACCOUNT,
                "alertId", alertId, "transactionId", "TX-LEAK-1")))).andReturn());
        mvc.perform(post("/api/incidents/" + incident.get("id").asLong() + "/notes").with(as("emeliya")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("note", "Called back on " + PHONE_LOCAL))));
        mvc.perform(post("/api/logs/" + ok.getId() + "/unmask").with(as("hilwa")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("justification", "Dispute for account " + ACCOUNT + " ticket CR-9"))));

        List<MockHttpServletRequestBuilder> reads = new ArrayList<>(List.of(
            get("/api/logs"), get("/api/logs/" + ok.getId()), get("/api/logs/export"), get("/api/logs/stats"),
            get("/api/transactions"), get("/api/transactions/TX-LEAK-1"), get("/api/transactions/TX-LEAK-1/logs"),
            get("/api/alerts"), get("/api/alerts/active"),
            get("/api/incidents"), get("/api/incidents/" + incident.get("id").asLong()), get("/api/incidents/summary"),
            get("/api/audit/pii"), get("/api/servers"), get("/api/ingestion/jobs"), get("/api/users"),
            get("/api/logs").param("search", ACCOUNT), get("/api/logs").param("search", PHONE_LOCAL).param("searchIn", "CUSTOMER")));
        for (String q : new String[] {"trace TX-LEAK-1", "show recent errors", "show active alerts", "show open incidents", "dashboard stats"}) {
            reads.add(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("query", q))));
        }

        List<String> leaks = new ArrayList<>();
        for (MockHttpServletRequestBuilder r : reads) {
            var res = mvc.perform(r.with(as("admin"))).andReturn().getResponse();
            String path = res.getStatus() + " " + r.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
            assertTrue(res.getStatus() < 500, path);
            String bodyText = new String(res.getContentAsByteArray(), StandardCharsets.UTF_8);
            for (String pii : new String[] {ACCOUNT, PHONE_INTL, PHONE_LOCAL, CREDITOR, "911223344"}) {
                if (bodyText.contains(pii)) {
                    leaks.add(path + " contains " + pii);
                }
            }
        }
        assertTrue(leaks.isEmpty(), "PII leaks: " + leaks);
    }
}
