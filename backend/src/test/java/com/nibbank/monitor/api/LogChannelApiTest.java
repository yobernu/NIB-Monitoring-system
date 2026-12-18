package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * The channel of a log entry. A channel says how a transaction reached the bank, so it belongs to the transaction
 * and not to the node that wrote the line: the entry point is chosen from the earliest entry (the node's configured
 * channel by default, overridden by a channel the line itself names) and every line of that transaction then
 * carries it. The Logs page filters on it, so both sources must reach the stored row.
 */
class LogChannelApiTest extends AbstractIntegrationTest {

    private static final String WSO2 = "nib-wso2-esb01";

    /** The channels on the stored rows of one transaction, read past the persistence context. */
    private List<String> storedChannels(String transactionId) {
        return jdbc.queryForList("SELECT channel FROM logs WHERE transaction_id = ? ORDER BY timestamp",
            String.class, transactionId);
    }

    private List<String> channelsOf(String query) throws Exception {
        JsonNode body = body(mvc.perform(get("/api/logs" + query).with(as("emeliya"))).andReturn());
        List<String> channels = new ArrayList<>();
        body.get("logs").forEach(n -> channels.add(n.get("channel").isNull() ? null : n.get("channel").asText()));
        return channels;
    }

    @Test
    @DisplayName("Without a channel in the line the entry takes the node's configured channel")
    void nodeChannelIsTheDefault() {
        LogEntry e = ingestPipe("2026-10-03 09:00:00.000 | INFO | nib-superapp-srv01 | TransferService | "
            + "TX-CH-0 | +251911223344 | 700012345678 | 10.00 | Transfer without a channel", true);
        assertEquals("SUPERAPP", e.getChannel(), "the node's channel, seeded on the SuperApp node");
    }

    @Test
    @DisplayName("A channel named in a JSON payload overrides the node's")
    void jsonPayloadChannelWins() {
        LogEntry e = ingest("[2026-10-03 09:01:00.000] [INFO] [" + WSO2 + "] [API_LOGGER] - Payload: "
            + "{\"transactionId\":\"TX-CH-1\",\"channel\":\"USSD\",\"amount\":25.0}", "XML_BRACKETED", WSO2, true);
        assertEquals("USSD", e.getChannel());
    }

    @Test
    @DisplayName("A channel element in an XML payload overrides the node's")
    void xmlPayloadChannelWins() {
        LogEntry e = ingest("[2026-10-03 09:02:00.000] [INFO] [" + WSO2 + "] [MediatorService] "
            + "<TransactionId>TX-CH-2</TransactionId><Channel>MOBILE_APP</Channel><Amount>30.00</Amount>",
            "XML_BRACKETED", WSO2, true);
        assertEquals("MOBILE_APP", e.getChannel());
    }

    @Test
    @DisplayName("Channel codes are normalised the way node channels are written")
    void channelCodesAreNormalised() {
        LogEntry punctuated = ingest("2026-10-03 09:04:00.000 [INFO] nib-t24-core01 T24PostingService: TX-CH-4 "
            + "Account 700012345678 debited 40.00 ETB Channel=agent-banking", "STRUCTURED_TEXT", "nib-t24-core01", true);
        assertEquals("AGENT_BANKING", punctuated.getChannel(), "lower case and punctuation become a code");

        LogEntry element = ingest("[2026-10-03 09:03:00.000] [INFO] [" + WSO2 + "] [MediatorService] "
            + "<TransactionId>TX-CH-3</TransactionId><Channel>Internet Banking</Channel>", "XML_BRACKETED", WSO2, true);
        assertEquals("INTERNET_BANKING", element.getChannel(), "an element has a boundary, so spaces are safe");
    }

    @Test
    @DisplayName("In running text the channel is one word, so a sentence is not swallowed")
    void plainTextChannelTakesOneWord() {
        LogEntry e = ingest("2026-10-03 09:03:30.000 [INFO] nib-t24-core01 T24PostingService: TX-CH-3B "
            + "Account 700012345678 debited 40.00 ETB channel: ussd request timed out waiting for the core",
            "STRUCTURED_TEXT", "nib-t24-core01", true);
        assertEquals("USSD", e.getChannel());
    }

    @Test
    @DisplayName("A word that is not a channel code leaves the node's channel in place")
    void nonsenseChannelIsIgnored() {
        LogEntry e = ingest("2026-10-03 09:05:00.000 [INFO] nib-t24-core01 T24PostingService: TX-CH-5 "
            + "Account 700012345678 debited 40.00 ETB channel: !!", "STRUCTURED_TEXT", "nib-t24-core01", true);
        assertEquals("T24_CORE", e.getChannel(), "falls back to the node's channel");
    }

    @Test
    @DisplayName("Every node that handles one transaction reports the channel it came in through")
    void everyHopReportsTheEntryPointChannel() {
        ingestPipe("2026-10-03 10:15:30.100 | INFO | nib-superapp-srv01 | TransferService | TX-CH-8 | "
            + "+251911223344 | 700012345678 | 80.00 | Transfer initiated", true);
        LogEntry wso2 = ingest("[2026-10-03 10:15:30.250] [INFO] [" + WSO2 + "] [MediatorService] "
            + "<TransactionId>TX-CH-8</TransactionId><Amount>80.00</Amount>", "XML_BRACKETED", WSO2, true);
        LogEntry t24 = ingest("2026-10-03 10:15:30.550 [INFO] nib-t24-core01 T24PostingService: TX-CH-8 "
            + "Account 700012345678 debited 80.00 ETB", "STRUCTURED_TEXT", "nib-t24-core01", true);

        assertEquals("SUPERAPP", wso2.getChannel(), "not WSO2_ESB: the transfer did not arrive through the ESB");
        assertEquals("SUPERAPP", t24.getChannel(), "not T24_CORE");
        assertEquals(List.of("SUPERAPP", "SUPERAPP", "SUPERAPP"), storedChannels("TX-CH-8"));
        assertEquals("SUPERAPP", traceRepo.findByTransactionId("TX-CH-8").orElseThrow().getChannel());
    }

    @Test
    @DisplayName("A line that belongs to no transaction has no channel")
    void infrastructureLinesHaveNoChannel() {
        LogEntry e = ingest("2026-10-03 10:16:00.000 [WARN] nib-t24-core01 T24PostingService: "
            + "Garbage collection pause 420 ms", "STRUCTURED_TEXT", "nib-t24-core01", true);
        assertNull(e.getTransactionId(), "the line carries no transaction reference");
        assertNull(e.getChannel(), "the node's channel would say no more than its name already does");
    }

    @Test
    @DisplayName("A hop that arrives late but happened first re-stamps the rows already stored")
    void aLaterArrivingEarlierHopRestampsStoredRows() {
        LogEntry t24 = ingest("2026-10-03 10:17:30.550 [INFO] nib-t24-core01 T24PostingService: TX-CH-9 "
            + "Account 700012345678 debited 90.00 ETB", "STRUCTURED_TEXT", "nib-t24-core01", true);
        assertEquals("T24_CORE", t24.getChannel(), "the only evidence so far says the core started it");

        // The SuperApp file is picked up afterwards, and its line is earlier: the entry point moves.
        ingestPipe("2026-10-03 10:17:30.100 | INFO | nib-superapp-srv01 | TransferService | TX-CH-9 | "
            + "+251911223344 | 700012345678 | 90.00 | Transfer initiated", true);

        assertEquals(List.of("SUPERAPP", "SUPERAPP"), storedChannels("TX-CH-9"),
            "the row written first is corrected, not left behind");
    }

    @Test
    @DisplayName("The Logs page filters by channel, and the filter lists node and entry channels")
    void filterAndChannelList() throws Exception {
        ingest("[2026-10-03 09:06:00.000] [INFO] [" + WSO2 + "] [API_LOGGER] - Payload: "
            + "{\"transactionId\":\"TX-CH-6\",\"channel\":\"ATM\",\"amount\":60.0}", "XML_BRACKETED", WSO2, true);
        ingestPipe("2026-10-03 09:07:00.000 | INFO | nib-superapp-srv01 | TransferService | TX-CH-7 | "
            + "+251911223344 | 700012345678 | 70.00 | Plain transfer", true);

        List<String> atm = channelsOf("?channel=ATM");
        assertEquals(1, atm.size(), "only the ATM entry");
        assertEquals("ATM", atm.get(0));

        assertEquals(List.of(), channelsOf("?channel=NO_SUCH_CHANNEL"));
        assertTrue(channelsOf("?channel=atm").contains("ATM"), "the filter is case-insensitive");

        JsonNode list = body(mvc.perform(get("/api/logs/channels").with(as("emeliya"))).andReturn());
        List<String> available = new ArrayList<>();
        list.forEach(n -> available.add(n.asText()));
        assertTrue(available.contains("ATM"), "a channel read from an entry: " + available);
        assertTrue(available.contains("SUPERAPP"), "a channel configured on a node: " + available);
        assertEquals(available.stream().sorted().toList(), available, "sorted for the dropdown");
    }
}
