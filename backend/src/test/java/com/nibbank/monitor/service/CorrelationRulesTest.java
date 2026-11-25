package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.TransactionHop;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** FR-5 correlation: codes decide the status, hops are ranked by time, TIMED_OUT is set and reversible. */
class CorrelationRulesTest extends AbstractIntegrationTest {

    @Autowired TransactionTemplate tx;
    @Autowired Clock clock;
    @Autowired RuleAlertPublisher publisher;

    private static final String SUPERAPP_ERROR_SUCCESS = "2026-10-01 10:00:00.1000|12|ERROR|Nib.Payments.P2P|P2P response\n"
        + "{\n  \"requestId\": \"FT26274ABC12\",\n  \"resultCode\": \"ACSC\"\n}";
    private static final String T24_POSTING = "2026-10-01 10:00:01.000 [INFO] nib-t24-core01 FUNDS.TRANSFER: FT26274ABC12 committed";

    private int run(TraceTimeoutService service) {
        Integer n = tx.execute(st -> service.markTimedOut());
        return n == null ? -1 : n;
    }

    private TransactionTrace trace(String id) {
        return tx.execute(s -> {
            TransactionTrace t = traceRepo.findByTransactionId(id).orElseThrow();
            t.getHops().size();
            return t;
        });
    }

    @Test
    @DisplayName("SuperApp success logged at ERROR with resultCode ACSC is SUCCESS, in either arrival order")
    void codeDecidesRegardlessOfOrder() {
        ingest(T24_POSTING, "STRUCTURED_TEXT", "nib-t24-core01", true);
        ingest(SUPERAPP_ERROR_SUCCESS, "PIPE_DELIMITED", "nib-superapp-srv01", true);
        TransactionTrace t = trace("FT26274ABC12");
        assertEquals("SUCCESS", t.getStatus());
        assertEquals("ACSC", t.getResponseCode());
        assertNull(t.getFailureReason());

        List<String> byRank = t.getHops().stream().sorted(Comparator.comparing(TransactionHop::getHopOrder))
            .map(TransactionHop::getServerName).toList();
        assertEquals(List.of("nib-superapp-srv01", "nib-t24-core01"), byRank, "ranked by time, not by arrival");
        assertEquals("SUPERAPP", t.getChannel(), "channel of the earliest entry");
        assertNotNull(t.getUpdatedAt());
    }

    @Test
    @DisplayName("ISO 20022 rejection: FAILED with response code and reject reason")
    void isoRejection() {
        ingest("[2026-10-01 11:05:00,001]  INFO {IpsInbound} - pacs.002\n<TxInfAndSts><OrgnlTxId>FT26274QWE12</OrgnlTxId>"
            + "<TxSts>RJCT</TxSts><StsRsnInf><Rsn><Cd>AC04</Cd></Rsn><AddtlInf>Account closed</AddtlInf></StsRsnInf></TxInfAndSts>",
            "XML_BRACKETED", "nib-ethswitch-gw01", true);
        TransactionTrace t = trace("FT26274QWE12");
        assertEquals("FAILED", t.getStatus());
        assertEquals("RJCT", t.getExecutionStatus());
        assertEquals("AC04: Account closed", t.getRejectReason());
        assertEquals("AC04: Account closed", t.getFailureReason());
        assertEquals("FAILED", t.getHops().get(0).getStatus());
    }

    @Test
    @DisplayName("The scheduled bean runs in its own transaction")
    void scheduledBean(@Autowired TraceTimeoutService bean) {
        assertDoesNotThrow(bean::markTimedOut);
    }

    @Test
    @DisplayName("No final status: TIMED_OUT after the time-out (one alert), back to IN_PROGRESS when more hops arrive")
    void timeoutIsReversible() {
        ingest("2026-10-01 10:00:00.000 | INFO | nib-superapp-srv01 | TransferService | TX-TO-1 | - | - | 10.00 | started", "PIPE_DELIMITED", "nib-superapp-srv01", true);
        assertEquals("IN_PROGRESS", trace("TX-TO-1").getStatus());

        TraceTimeoutService notYet = new TraceTimeoutService(traceRepo, publisher, clock, 15);
        assertEquals(0, run(notYet), "nothing times out before the grace period has passed since arrival");

        TraceTimeoutService later = new TraceTimeoutService(traceRepo, publisher, Clock.offset(clock, Duration.ofMinutes(20)), 15);
        assertEquals(1, run(later));
        TransactionTrace timedOut = trace("TX-TO-1");
        assertEquals("TIMED_OUT", timedOut.getStatus());
        assertTrue(timedOut.getFailureReason().contains("15 minutes"));
        List<AlertEvent> alerts = alertRepo.findAll().stream().filter(a -> a.getRuleKey() != null && a.getRuleKey().startsWith("TIMEOUT:")).toList();
        assertEquals(1, alerts.size());
        assertEquals("TIMEOUT:nib-superapp-srv01", alerts.get(0).getRuleKey(), "attributed to the node it stalled after");
        assertEquals("TX-TO-1", alerts.get(0).getTransactionId());
        assertEquals(0, run(later), "already timed out");

        ingest("[2026-10-01 10:00:02.000] [INFO] [nib-wso2-esb01] [Mediator] <TransactionId>TX-TO-1</TransactionId><Message>late hop</Message>",
            "XML_BRACKETED", "nib-wso2-esb01", true);
        assertEquals("IN_PROGRESS", trace("TX-TO-1").getStatus(), "new evidence re-opens the transaction");
    }

    @Test
    @DisplayName("A time-out of 0 disables the rule")
    void disabledTimeout() {
        ingest("2026-10-01 10:00:00.000 | INFO | nib-superapp-srv01 | TransferService | TX-TO-2 | - | - | 10.00 | started", "PIPE_DELIMITED", "nib-superapp-srv01", true);
        TraceTimeoutService off = new TraceTimeoutService(traceRepo, publisher, Clock.offset(clock, Duration.ofDays(1)), 0);
        assertEquals(0, run(off));
    }
}
