package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Issue #4: the Logs page filters on a date range. Both ends are inclusive, and a plain date means the whole of
 * that day — "from 25 September to 27 September" has to return the 27th, not stop at its first second.
 */
class LogDateRangeApiTest extends AbstractIntegrationTest {

    @BeforeEach
    void history() {
        ingestPipe("2026-09-25 09:12:00.100 | INFO | nib-superapp-srv01 | TransferService | TX-DR-1 | "
            + "+251911445566 | 700023456789 | 1200.00 | Transfer on the twenty-fifth", false);
        ingestPipe("2026-09-27 16:22:00.100 | INFO | nib-superapp-srv01 | TransferService | TX-DR-2 | "
            + "+251914667788 | 700067890123 | 4500.00 | Transfer on the twenty-seventh", false);
        ingestPipe("2026-09-27 23:59:59.900 | WARN | nib-superapp-srv01 | BatchService | "
            + "End of day on the twenty-seventh, one tenth of a second before midnight", false);
        ingestPipe("2026-09-30 17:33:00.100 | INFO | nib-superapp-srv01 | TransferService | TX-DR-3 | "
            + "+251916889900 | 700089012345 | 9800.00 | Transfer on the thirtieth", false);
    }

    private List<String> timestampsIn(String query) throws Exception {
        JsonNode body = body(mvc.perform(get("/api/logs" + query).with(as("emeliya"))).andReturn());
        List<String> stamps = new ArrayList<>();
        body.get("logs").forEach(n -> stamps.add(n.get("timestamp").asText().substring(0, 10)));
        return stamps;
    }

    @Test
    @DisplayName("A range covers both end days in full")
    void rangeIsInclusiveOfBothDays() throws Exception {
        assertEquals(List.of("2026-09-27", "2026-09-27", "2026-09-25"), timestampsIn("?from=2026-09-25&to=2026-09-27"),
            "the last entry of the 27th is inside a range that ends on the 27th");
        assertEquals(List.of("2026-09-25"), timestampsIn("?from=2026-09-25&to=2026-09-25"), "a single day");
        assertEquals(List.of(), timestampsIn("?from=2026-09-26&to=2026-09-26"), "a day with nothing on it");
    }

    @Test
    @DisplayName("One end of the range may be left open")
    void openEndedRanges() throws Exception {
        assertEquals(List.of("2026-09-30", "2026-09-27", "2026-09-27"), timestampsIn("?from=2026-09-26"));
        assertEquals(List.of("2026-09-25"), timestampsIn("?to=2026-09-26"));
    }

    @Test
    @DisplayName("A time may be given as well as a date, to cut the day finer")
    void rangeAcceptsATime() throws Exception {
        assertEquals(List.of("2026-09-27"), timestampsIn("?from=2026-09-27T20:00&to=2026-09-29"),
            "only the end-of-day entry is after 20:00");
    }

    @Test
    @DisplayName("The range narrows the CSV export the same way")
    void exportHonoursTheRange() throws Exception {
        MvcResult r = mvc.perform(get("/api/logs/export").param("from", "2026-09-30").with(as("emeliya"))).andReturn();
        String csv = r.getResponse().getContentAsString();
        assertTrue(csv.contains("TX-DR-3"), "the entry inside the range");
        assertTrue(!csv.contains("TX-DR-1") && !csv.contains("TX-DR-2"), "nothing from before it:\n" + csv);
    }

    @Test
    @DisplayName("A range that cannot be read, or that ends before it starts, is rejected with a reason")
    void badRangesAreRejected() throws Exception {
        MvcResult unreadable = mvc.perform(get("/api/logs").param("from", "25/09/2026").with(as("emeliya"))).andReturn();
        assertEquals(400, unreadable.getResponse().getStatus());
        assertTrue(unreadable.getResponse().getContentAsString().contains("2026-10-01"),
            "the message shows the shape that is accepted");

        MvcResult backwards = mvc.perform(get("/api/logs")
            .param("from", "2026-09-30").param("to", "2026-09-25").with(as("emeliya"))).andReturn();
        assertEquals(400, backwards.getResponse().getStatus());
    }
}
