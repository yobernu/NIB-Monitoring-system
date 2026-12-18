package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.TransactionHop;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** FR-2.1 correlation, FR-2.3 Transactions ledger + drill-down endpoints. */
class TransactionApiTest extends AbstractIntegrationTest {

    @BeforeEach
    void seed() {
        // TX-OK-1 : SuperApp -> WSO2 -> T24 (success)
        ingestPipe("2026-10-01 10:15:30.100 | INFO | nib-superapp-srv01 | TransferService | TX-OK-1 | +251911223344 | 700012345678 | 2500.00 | Customer initiated transfer", true);
        ingest("[2026-10-01 10:15:30.250] [INFO] [nib-wso2-esb01] [MediatorService] <TransactionId>TX-OK-1</TransactionId><SenderAccount>700012345678</SenderAccount><Amount>2500.00</Amount><Message>Routed to T24</Message>",
            "XML_BRACKETED", "nib-wso2-esb01", true);
        ingest("2026-10-01 10:15:30.900 [INFO] nib-t24-core01 T24Posting: TX-OK-1 Account 700012345678 debited 2500.00 ETB",
            "STRUCTURED_TEXT", "nib-t24-core01", true);

        // TX-FAIL-2 : SuperApp -> WSO2 error (insufficient funds)
        ingestPipe("2026-10-01 10:17:00.050 | INFO | nib-superapp-srv01 | TransferService | TX-FAIL-2 | +251933445566 | 700055443322 | 50000.00 | High-value merchant payment", true);
        ingest("[2026-10-01 10:17:00.600] [ERROR] [nib-wso2-esb01] [MediatorService] <TransactionId>TX-FAIL-2</TransactionId><Message>T24 returned debit failure: Insufficient Funds</Message><Exception>PostingException: Insufficient available funds</Exception>",
            "XML_BRACKETED", "nib-wso2-esb01", true);
    }

    private JsonNode list(String query) throws Exception {
        return body(mvc.perform(get("/api/transactions" + query).with(as("taye"))).andExpect(status().isOk()).andReturn());
    }

    private List<String> ids(JsonNode b) {
        List<String> ids = new ArrayList<>();
        b.get("transactions").forEach(n -> ids.add(n.get("transactionId").asText()));
        return ids;
    }

    @Test
    void correlatesHopsAcrossServers() {
        TransactionTrace ok = traceRepo.findByTransactionId("TX-OK-1").orElseThrow();
        assertEquals("SUCCESS", ok.getStatus());
        assertEquals(3, ok.getHops().size());
        assertEquals(List.of("nib-superapp-srv01", "nib-wso2-esb01", "nib-t24-core01"), ok.getHops().stream()
            .sorted(java.util.Comparator.comparing(TransactionHop::getHopOrder)).map(TransactionHop::getServerName).toList(),
            "hops are ranked chronologically");
        assertEquals(List.of(1, 2, 3), ok.getHops().stream().map(TransactionHop::getHopOrder).sorted().toList());
        assertEquals("SUPERAPP", ok.getChannel(), "channel of the earliest entry (node profile)");
        assertEquals("700012345678", ok.getSourceAccount());
        assertEquals(0, new java.math.BigDecimal("2500.00").compareTo(ok.getAmount()));

        TransactionTrace fail = traceRepo.findByTransactionId("TX-FAIL-2").orElseThrow();
        assertEquals("FAILED", fail.getStatus());
        assertTrue(fail.getFailureReason().contains("Insufficient"));
        assertTrue(fail.getHops().stream().anyMatch(h -> "FAILED".equals(h.getStatus()) && h.getServerName().equals("nib-wso2-esb01")));
    }

    @Test
    void duplicateLogForSameServerAndServiceDoesNotDuplicateHop() {
        ingestPipe("2026-10-01 10:15:30.300 | INFO | nib-superapp-srv01 | TransferService | TX-OK-1 | +251911223344 | 700012345678 | 2500.00 | Transfer acknowledged", true);
        assertEquals(3, traceRepo.findByTransactionId("TX-OK-1").orElseThrow().getHops().size());
    }

    @Test
    @DisplayName("A later success log does not flip a FAILED trace back to SUCCESS")
    void failedTraceStaysFailed() {
        ingest("2026-10-01 10:17:01.000 [INFO] nib-t24-core01 T24Posting: TX-FAIL-2 reversal recorded",
            "STRUCTURED_TEXT", "nib-t24-core01", true);
        assertEquals("FAILED", traceRepo.findByTransactionId("TX-FAIL-2").orElseThrow().getStatus());
    }

    @Test
    void listEnvelopeAndPaging() throws Exception {
        JsonNode b = list("?page=0&size=1");
        assertEquals(1, b.get("transactions").size());
        assertEquals(2, b.get("totalItems").asInt());
        assertEquals(2, b.get("totalPages").asInt());
        assertEquals("TX-FAIL-2", ids(b).get(0), "default sort = newest startTime first");
    }

    @Test
    void statusFilterIsCaseInsensitiveAndAllIsIgnored() throws Exception {
        assertEquals(List.of("TX-FAIL-2"), ids(list("?status=FAILED")));
        assertEquals(List.of("TX-FAIL-2"), ids(list("?status=failed")));
        assertEquals(List.of("TX-OK-1"), ids(list("?status=SUCCESS")));
        assertEquals(2, list("?status=ALL").get("totalItems").asInt());
        assertEquals(400, statusOf(get("/api/transactions?status=NOPE").with(as("taye"))));
        assertEquals(0, list("?status=timed_out").get("totalItems").asInt());
    }

    @Test
    @DisplayName("Reference search matches any part of the transaction ID, as the Logs page does")
    void searchByTransactionId() throws Exception {
        assertEquals(List.of("TX-OK-1"), ids(list("?search=tx-ok")));
        assertEquals(0, list("?search=does-not-exist").get("totalItems").asInt());
        assertEquals(List.of("TX-FAIL-2", "TX-OK-1"), ids(list("?search=TX-")).stream().sorted().toList(), "prefix");
        assertEquals(List.of("TX-OK-1"), ids(list("?search=OK-1")), "suffix");
        assertEquals(List.of("TX-OK-1"), ids(list("?search=X-OK")), "middle");
    }

    @Test
    @DisplayName("Customer search: full, partial or suffix account or phone (any phone spelling); never names")
    void customerSearchMatchesPartialNumbers() throws Exception {
        assertEquals(List.of("TX-OK-1"), ids(list("?search=700012345678")));
        assertEquals(List.of("TX-FAIL-2"), ids(list("?search=0933445566")));
        assertEquals(List.of("TX-FAIL-2"), ids(body(mvc.perform(get("/api/transactions").param("search", "+251 933 445 566")
            .with(as("taye"))).andExpect(status().isOk()).andReturn())));
        assertEquals(List.of("TX-OK-1"), ids(list("?search=70001234")), "account prefix");
        assertEquals(List.of("TX-OK-1"), ids(list("?search=5678")), "account suffix");
        assertEquals(List.of("TX-FAIL-2"), ids(list("?search=5566")), "phone suffix");
        assertTrue(ids(list("?search=Customer")).isEmpty(), "remarks/names are not searchable");
    }

    @Test
    void detailReturnsTraceWithHops() throws Exception {
        JsonNode b = body(mvc.perform(get("/api/transactions/TX-OK-1").with(as("taye"))).andExpect(status().isOk()).andReturn());
        assertEquals("TX-OK-1", b.get("transactionId").asText());
        assertEquals(3, b.get("hops").size());
        assertEquals("SUCCESS", b.get("status").asText());
        b.get("hops").forEach(h -> assertFalse(h.has("trace"), "hop must not serialize its parent (cycle)"));
    }

    @Test
    void detailUnknownIs404() throws Exception {
        assertEquals(404, statusOf(get("/api/transactions/TX-NOPE").with(as("taye"))));
    }

    @Test
    void correlatedLogsAreChronologicalAndMasked() throws Exception {
        JsonNode logs = body(mvc.perform(get("/api/transactions/TX-OK-1/logs").with(as("taye"))).andExpect(status().isOk()).andReturn());
        assertEquals(3, logs.size());
        List<String> servers = new ArrayList<>();
        logs.forEach(l -> servers.add(l.get("serverName").asText()));
        assertEquals(List.of("nib-superapp-srv01", "nib-wso2-esb01", "nib-t24-core01"), servers);
        assertEquals("7000****5678", logs.get(0).get("accountNumber").asText());
        assertEquals(0, body(mvc.perform(get("/api/transactions/TX-NOPE/logs").with(as("taye"))).andReturn()).size());
    }

    @Test
    void statsCounts() throws Exception {
        JsonNode s = body(mvc.perform(get("/api/transactions/stats").with(as("taye"))).andExpect(status().isOk()).andReturn());
        assertEquals(2, s.get("totalTransactions").asInt());
        assertEquals(1, s.get("successCount").asInt());
        assertEquals(1, s.get("failedCount").asInt());
        assertEquals(5, s.get("activeHops").asInt());
    }

    @Test
    @DisplayName("Robustness: unknown sort field is a client error, not a 500")
    void invalidSortIs4xx() throws Exception {
        int s = statusOf(get("/api/transactions?sortBy=doesNotExist").with(as("taye")));
        assertTrue(s >= 400 && s < 500, "got HTTP " + s);
    }

    @Test
    @DisplayName("Security (FR-4.1): ledger list must not expose plaintext account / phone")
    void listDoesNotLeakPii() throws Exception {
        String raw = mvc.perform(get("/api/transactions").with(as("taye"))).andReturn().getResponse().getContentAsString();
        assertFalse(raw.contains("700012345678"), "plaintext account in /api/transactions");
        assertFalse(raw.contains("+251911223344"), "plaintext phone in /api/transactions");
    }

    @Test
    @DisplayName("Security (FR-4.1): transaction detail must not expose plaintext account / phone")
    void detailDoesNotLeakPii() throws Exception {
        MvcResult r = mvc.perform(get("/api/transactions/TX-OK-1").with(as("taye"))).andReturn();
        String raw = r.getResponse().getContentAsString();
        assertFalse(raw.contains("700012345678"), "plaintext account in /api/transactions/{id}");
        assertFalse(raw.contains("+251911223344"), "plaintext phone in /api/transactions/{id}");
    }
}
