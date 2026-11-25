package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** FR-8.2 rule-based assistant: same permissions as the API it summarises, real answers only. */
class AssistantTest extends AbstractIntegrationTest {

    private JsonNode ask(String user, String q) throws Exception {
        return body(mvc.perform(post("/api/chat").with(as(user)).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("query", q)))).andReturn());
    }

    private void seedFailingTransfer() {
        ingestPipe("2026-10-01 10:00:00.000 | ERROR | nib-superapp-srv01 | TransferService | TX-AST-1 | +251911223344 | 700012345678 | 10.00 | Ledger timeout for customer", true);
        ingest("[2026-10-01 10:00:01.000] [ERROR] [nib-wso2-esb01] [MediatorService] <TransactionId>TX-AST-2</TransactionId><Message>Mediation fault downstream</Message>",
            "XML_BRACKETED", "nib-wso2-esb01", true);
    }

    @Test
    @DisplayName("RBAC: alerts and incidents need ALERTS_MANAGE — refused for Support, answered for the Operator")
    void alertsAndIncidentsFollowApiPermissions() throws Exception {
        seedFailingTransfer();
        for (String q : new String[] {"list unacknowledged alerts", "show open incidents", "any alarms?"}) {
            JsonNode support = ask("taye", q);
            assertEquals("NOT_PERMITTED", support.get("type").asText(), q);
            assertNull(support.get("data"), "no data leaks with a refusal: " + q);
            assertFalse(support.get("reply").asText().contains("Ledger timeout"), q);
        }
        JsonNode operator = ask("emeliya", "list unacknowledged alerts");
        assertEquals("ALERTS", operator.get("type").asText());
        assertEquals(2, operator.get("data").size());
        assertEquals("INCIDENTS", ask("emeliya", "show open incidents").get("type").asText());
    }

    @Test
    @DisplayName("Help lists only what the caller may ask")
    void helpIsTailoredToTheRole() throws Exception {
        String support = ask("taye", "help").get("reply").asText();
        assertTrue(support.contains("Trace FT26208HRF1H"));
        assertFalse(support.contains("unacknowledged alerts"), support);
        assertTrue(ask("emeliya", "help").get("reply").asText().contains("unacknowledged alerts"));
    }

    @Test
    @DisplayName("Unmatched questions run a real, masked full-text search over stored log messages")
    void fallbackSearchIsReal() throws Exception {
        seedFailingTransfer();
        JsonNode hit = ask("taye", "anything about ledger timeout?");
        assertEquals("SEARCH_RESULTS", hit.get("type").asText());
        assertEquals(1, hit.get("data").size());
        assertEquals("TX-AST-1", hit.get("data").get(0).get("transactionId").asText());
        assertFalse(hit.toString().contains("700012345678"), "results stay masked");

        JsonNode miss = ask("taye", "show me something about quasar wobble");
        assertEquals("SEARCH_RESULTS", miss.get("type").asText());
        assertTrue(miss.get("reply").asText().startsWith("No stored log lines"), miss.toString());
        assertFalse(miss.get("reply").asText().contains("I searched"), "no claims of a search that did not happen");
    }

    @Test
    @DisplayName("Errors can be scoped to a named node; latency and FT-reference traces are answered from data")
    void nodeLatencyAndReferenceIntents() throws Exception {
        seedFailingTransfer();
        JsonNode wso2 = ask("taye", "critical failures on WSO2 ESB");
        assertEquals("ERROR_LOGS", wso2.get("type").asText());
        assertEquals(1, wso2.get("data").size());
        assertEquals("nib-wso2-esb01", wso2.get("data").get(0).get("serverName").asText());

        JsonNode latency = ask("taye", "what is the transaction latency?");
        assertEquals("LATENCY", latency.get("type").asText());

        JsonNode unknownFt = ask("taye", "trace ft26208hrf1h");
        assertEquals("TRACE_NOT_FOUND", unknownFt.get("type").asText());
        assertTrue(unknownFt.get("reply").asText().contains("FT26208HRF1H"));
        assertEquals("TRANSACTION_TRACE", ask("taye", "what happened to TX-AST-1?").get("type").asText());
    }

    @Test
    void emptyAlertListMakesNoClaimsAboutIncidents() throws Exception {
        JsonNode none = ask("emeliya", "show alerts");
        assertEquals("NO_ALERTS", none.get("type").asText());
        assertFalse(none.get("reply").asText().toLowerCase().contains("incident"));
    }
}
