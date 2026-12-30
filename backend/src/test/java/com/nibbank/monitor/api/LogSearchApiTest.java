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
        ingest("2026-10-01 10:00:05.000 [INFO] nib-t24-core01 T24LivePosting: TX-LIVE-7772 Account 700099883555 debited 750.00 ETB ledger updated",
            "STRUCTURED_TEXT", "nib-t24-core01", true);
    }

    private List<String> txIds(MockHttpServletRequestBuilder request) throws Exception {
        JsonNode body = body(mvc.perform(request.with(as("emeliya"))).andReturn());
        List<String> ids = new ArrayList<>();
        body.get("logs").forEach(n -> ids.add(n.get("transactionId").isNull() ? null : n.get("transactionId").asText()));
        ids.sort(java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())); // entries without a transaction id sort last
        return ids;
    }

    private MockHttpServletRequestBuilder search(String term, String in) {
        MockHttpServletRequestBuilder r = get("/api/logs").param("search", term);
        return in == null ? r : r.param("searchIn", in);
    }

    @Test
    @DisplayName("Text: words, half-texts and suffixes match message, service name or server name")
    void fullTextAndSuffixWords() throws Exception {
        assertEquals(List.of("TX-B-200"), txIds(search("transfer fail", null)));
        assertEquals(List.of("TX-A-100", "TX-B-200"), txIds(search("custom", null)));
        assertEquals(List.of("TXA-9"), txIds(search("biller", null)), "service name is searchable");
        assertEquals(List.of("TX-A-100", "TX-B-200"), txIds(search("ransfer", null)), "half-text / inner substring matches");
        assertEquals(List.of("TX-B-200"), txIds(search("ailed", null)), "word suffix matches");
        assertEquals(List.of("TX-A-100"), txIds(search("lpha", "TEXT")), "suffix matches in explicit TEXT scope");
        assertEquals(1, txIds(search("healthcheck", "TEXT")).size());
    }

    @Test
    @DisplayName("Transaction: case-insensitive prefix, middle and suffix on the transaction ID")
    void transactionSubstringAndSuffix() throws Exception {
        assertEquals(List.of("TX-A-100"), txIds(search("tx-a", "TRANSACTION")));
        assertEquals(List.of("TX-A-100", "TX-B-200", "TX-LIVE-7772"), txIds(search("TX-", "TRANSACTION")));
        assertEquals(List.of("TX-A-100"), txIds(search("A-100", "TRANSACTION")), "suffix matches");
        assertEquals(List.of("TX-B-200"), txIds(search("200", "TRANSACTION")), "trailing digit suffix matches");
        assertEquals(List.of("TX-LIVE-7772"), txIds(search("7772", "TRANSACTION")), "live tx suffix matches");
        assertTrue(txIds(search("customer", "TRANSACTION")).isEmpty());
    }

    @Test
    @DisplayName("Customer: full, partial and suffix account number or phone, in any phone spelling")
    void customerExactAndSuffix() throws Exception {
        assertEquals(List.of("TX-A-100"), txIds(search("700012345678", "CUSTOMER")));
        assertEquals(List.of("TX-A-100"), txIds(search("0911223344", "CUSTOMER")));
        assertEquals(List.of("TX-B-200"), txIds(search("+251 922 334 455", "CUSTOMER")));
        assertEquals(List.of("TX-A-100"), txIds(search("70001234", "CUSTOMER")), "partial account prefix matches");
        assertEquals(List.of("TX-A-100", "TX-B-200"), txIds(search("5678", "CUSTOMER")), "account substring matches");
        assertEquals(List.of("TX-B-200"), txIds(search("6789", "CUSTOMER")), "account suffix matches");
        assertEquals(List.of("TX-B-200"), txIds(search("4455", "CUSTOMER")), "phone suffix matches");
        assertEquals(List.of("TX-A-100"), txIds(search("091122", "CUSTOMER")), "partial local phone prefix matches");
        assertEquals(List.of("TX-LIVE-7772"), txIds(search("3555", "CUSTOMER")), "account suffix 3555 matches T24 log");
        assertEquals(List.of("TX-LIVE-7772"), txIds(search("3555", null)), "account suffix 3555 matches in AUTO");
        assertEquals(List.of("TX-LIVE-7772"), txIds(search("3555", "TEXT")), "3555 matches message text in TEXT");
    }

    @Test
    @DisplayName("Auto: identifiers match transaction, account, phone, message, service or server (including suffixes)")
    void autoIdentifiers() throws Exception {
        assertEquals(List.of("TX-A-100"), txIds(search("tx-a-100", null)));
        assertEquals(List.of("TX-A-100"), txIds(search("a-100", null)));
        assertEquals(List.of("TX-B-200"), txIds(search("700023456789", null)));
        assertEquals(List.of("TX-B-200"), txIds(search("6789", null)));
        assertEquals(List.of("TX-A-100"), txIds(search("+251911223344", null)));
        assertEquals(List.of("TX-B-200"), txIds(search("4455", null)));
        assertEquals(4, txIds(search("srv01", null)).size(), "server suffix matches in AUTO");
    }

    @Test
    @DisplayName("Suffix 3555 returns masked accountNumber and masked message for TX-LIVE-7772")
    void suffix3555ReturnsMaskedFields() throws Exception {
        JsonNode body = body(mvc.perform(search("3555", "CUSTOMER").with(as("emeliya"))).andReturn());
        assertEquals(1, body.get("logs").size());
        JsonNode entry = body.get("logs").get(0);
        assertEquals("TX-LIVE-7772", entry.get("transactionId").asText());
        assertEquals("7000****3555", entry.get("accountNumber").asText());
        assertEquals("TX-LIVE-7772 Account 7000****3555 debited 750.00 ETB ledger updated", entry.get("message").asText());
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
