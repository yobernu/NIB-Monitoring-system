package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Phase 3 search: full-text words, transaction prefix, exact customer identifiers (H2 emulates MySQL FULLTEXT). */
class LogSearchApiTest extends AbstractIntegrationTest {

    @BeforeEach
    void seed() {
        ingestPipe("2026-10-01 10:00:01.000 | INFO | nib-superapp-srv01 | TransferService | TX-A-100 | +251911223344 | 700012345678 | 100.00 | Customer transfer alpha", true);
        ingestPipe("2026-10-01 10:00:02.000 | ERROR | nib-superapp-srv01 | TransferService | TX-B-200 | +251922334455 | 700023456789 | 200.00 | Customer transfer beta failed", true);
        ingestPipe("2026-10-01 10:00:03.000 | INFO | nib-superapp-srv01 | HealthCheckService | Heartbeat OK", true);
        ingestPipe("2026-10-01 10:00:04.000 | WARN | nib-superapp-srv01 | BillerService | TXA-9 | - | - | - | Biller response slow", true);
    }

    private List<String> txIds(MockHttpServletRequestBuilder request) throws Exception {
        JsonNode body = body(mvc.perform(request.with(as("emeliya"))).andReturn());
        List<String> ids = new ArrayList<>();
        body.get("logs").forEach(n -> ids.add(n.get("transactionId").isNull() ? null : n.get("transactionId").asText()));
        ids.sort(null);
        return ids;
    }

    private MockHttpServletRequestBuilder search(String term, String in) {
        MockHttpServletRequestBuilder r = get("/api/logs").param("search", term);
        return in == null ? r : r.param("searchIn", in);
    }

    @Test
    @DisplayName("Text: every word must match a word prefix in the message or service name")
    void fullTextWords() throws Exception {
        assertEquals(List.of("TX-B-200"), txIds(search("transfer fail", null)));
        assertEquals(List.of("TX-A-100", "TX-B-200"), txIds(search("custom", null)));
        assertEquals(List.of("TXA-9"), txIds(search("biller", null)), "service name is searchable");
        assertTrue(txIds(search("ransfer", null)).isEmpty(), "full-text matches word prefixes, not inner substrings");
        assertEquals(1, txIds(search("healthcheck", "TEXT")).size());
    }

    @Test
    @DisplayName("Transaction: case-insensitive prefix on the transaction ID only")
    void transactionPrefix() throws Exception {
        assertEquals(List.of("TX-A-100"), txIds(search("tx-a", "TRANSACTION")));
        assertEquals(List.of("TX-A-100", "TX-B-200"), txIds(search("TX-", "TRANSACTION")));
        assertTrue(txIds(search("A-100", "TRANSACTION")).isEmpty(), "prefix, not substring");
        assertTrue(txIds(search("customer", "TRANSACTION")).isEmpty());
    }

    @Test
    @DisplayName("Customer: exact account number or phone, in any common phone spelling")
    void customerExact() throws Exception {
        assertEquals(List.of("TX-A-100"), txIds(search("700012345678", "CUSTOMER")));
        assertEquals(List.of("TX-A-100"), txIds(search("0911223344", "CUSTOMER")));
        assertEquals(List.of("TX-B-200"), txIds(search("+251 922 334 455", "CUSTOMER")));
        assertTrue(txIds(search("70001234", "CUSTOMER")).isEmpty(), "no partial account matches");
    }

    @Test
    @DisplayName("Auto: identifiers with digits match transaction prefix or exact account/phone")
    void autoIdentifiers() throws Exception {
        assertEquals(List.of("TX-A-100"), txIds(search("tx-a-100", null)));
        assertEquals(List.of("TX-B-200"), txIds(search("700023456789", null)));
        assertEquals(List.of("TX-A-100"), txIds(search("+251911223344", null)));
    }

    @Test
    void results_stayMasked() throws Exception {
        String raw = mvc.perform(search("700012345678", "CUSTOMER").with(as("emeliya"))).andReturn().getResponse().getContentAsString();
        assertFalse(raw.contains("700012345678"), "searching by a customer id must not reveal it unmasked");
    }

    @Test
    void invalidScopeIs400() throws Exception {
        assertEquals(400, statusOf(search("x", "EVERYWHERE").with(as("emeliya"))));
    }

    @Test
    @DisplayName("CSV export applies the same search scope")
    void exportHonoursScope() throws Exception {
        String csv = new String(mvc.perform(get("/api/logs/export").param("search", "tx-b").param("searchIn", "TRANSACTION")
            .with(as("emeliya"))).andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertTrue(csv.contains("TX-B-200"));
        assertFalse(csv.contains("TX-A-100"));
    }
}
