package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.TransactionHop;
import com.nibbank.monitor.entity.TransactionTrace;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Set;

import static com.nibbank.monitor.service.TraceStatusEvaluator.*;
import static org.junit.jupiter.api.Assertions.*;

/** Order-independent transaction status from the stored evidence. */
class TraceStatusEvaluatorTest {

    private static final Set<String> TERMINAL = Set.of("t24");

    private static TransactionHop hop(String server, String code, boolean errorLevel, int second) {
        TransactionHop h = new TransactionHop();
        h.setServerName(server);
        h.setServiceName("svc");
        h.setResponseCode(code);
        h.setErrorMessage(errorLevel ? "error on " + server : null);
        h.setRequestTimestamp(LocalDateTime.of(2026, 10, 1, 10, 0, second));
        return h;
    }

    private static TransactionTrace trace(TransactionHop... hops) {
        TransactionTrace t = new TransactionTrace("FT26274ABC12", null, LocalDateTime.of(2026, 10, 1, 10, 0));
        for (TransactionHop h : hops) {
            t.addHop(h);
        }
        return t;
    }

    @Test
    @DisplayName("A success code beats an ERROR level (SuperApp logs successful P2P at ERROR)")
    void successCodeBeatsErrorLevel() {
        assertEquals(SUCCESS, traceStatus(trace(hop("superapp", "ACSC", true, 0)), TERMINAL::contains));
        assertEquals(SUCCESS, hopStatus(hop("superapp", "ACSC", true, 0)));
    }

    @Test
    @DisplayName("A failure code anywhere wins, whatever else was seen")
    void failureCodeWins() {
        assertEquals(FAILED, traceStatus(trace(hop("superapp", "00", false, 0), hop("ethswitch", "51", false, 1)), TERMINAL::contains));
        TransactionTrace t = trace(hop("wso2", null, false, 0));
        t.setExecutionStatus("RJCT");
        assertEquals(FAILED, traceStatus(t, TERMINAL::contains));
    }

    @Test
    @DisplayName("An ERROR hop is not hidden by a later plain INFO terminal hop")
    void errorBeatsTerminalInfo() {
        assertEquals(FAILED, traceStatus(trace(hop("wso2", null, true, 0), hop("t24", null, false, 1)), TERMINAL::contains));
    }

    @Test
    void terminalHopCompletes() {
        assertEquals(SUCCESS, traceStatus(trace(hop("superapp", null, false, 0), hop("t24", null, false, 1)), TERMINAL::contains));
        assertEquals(IN_PROGRESS, traceStatus(trace(hop("superapp", null, false, 0), hop("t24", "PDNG", false, 1)), TERMINAL::contains),
            "a pending code at the terminal hop is not final");
        assertEquals(IN_PROGRESS, traceStatus(trace(hop("superapp", null, false, 0)), TERMINAL::contains));
    }

    @Test
    @DisplayName("decisiveCode: failure > success > first seen, regardless of arrival order")
    void decisiveCodeIsOrderIndependent() {
        assertEquals("RJCT", decisiveCode(decisiveCode(null, "ACSC"), "RJCT"));
        assertEquals("RJCT", decisiveCode(decisiveCode(null, "RJCT"), "ACSC"));
        assertEquals("ACSC", decisiveCode(decisiveCode(null, "PDNG"), "ACSC"));
        assertEquals("ACSC", decisiveCode(decisiveCode(null, "ACSC"), "PDNG"));
        assertEquals("PDNG", decisiveCode("PDNG", null));
    }

    @Test
    void failureReasonPrefersRejectReasonThenHopErrorThenCodeMeaning() {
        TransactionTrace rejected = trace(hop("ethswitch", "RJCT", false, 0));
        rejected.setRejectReason("AC04: Account closed");
        assertEquals("AC04: Account closed", failureReason(rejected));
        assertEquals("error on wso2", failureReason(trace(hop("superapp", null, false, 0), hop("wso2", null, true, 1))));
        assertTrue(failureReason(trace(hop("ethswitch", "51", false, 0))).startsWith("Response code 51"));
    }
}
