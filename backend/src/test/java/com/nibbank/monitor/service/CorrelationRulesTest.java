package com.nibbank.monitor.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.TransactionHop;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** FR-5 correlation: codes decide the status, hops are ranked by time, TIMED_OUT is set and reversible. */
class CorrelationRulesTest extends AbstractIntegrationTest {

    @Autowired TransactionTemplate tx;
    @Autowired Clock clock;
    @Autowired RuleAlertPublisher publisher;
    @Autowired ServerNodeRepository nodeRepo;

    private static final String SUPERAPP_ERROR_SUCCESS = "2026-10-01 10:00:00.1000|12|ERROR|Nib.Payments.P2P|P2P response\n"
        + "{\n  \"requestId\": \"FT26274ABC12\",\n  \"resultCode\": \"ACSC\"\n}";
    private static final String T24_POSTING = "2026-10-01 10:00:01.000 [INFO] nib-t24-core01 FUNDS.TRANSFER: FT26274ABC12 committed";

    /** A time-out service as configured in production, but with its own clock and live window. */
    private TraceTimeoutService timeouts(Clock at, int timeoutMinutes, int liveWindowMinutes) {
        return new TraceTimeoutService(traceRepo, nodeRepo, publisher, at, timeoutMinutes, liveWindowMinutes);
    }

    private List<AlertEvent> timeoutAlerts() {
        return alertRepo.findAll().stream().filter(a -> a.getRuleKey() != null && a.getRuleKey().startsWith("TIMEOUT:")).toList();
    }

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

        TraceTimeoutService notYet = timeouts(clock, 15, 0);
        assertEquals(0, run(notYet), "nothing times out before the grace period has passed since arrival");

        TraceTimeoutService later = timeouts(Clock.offset(clock, Duration.ofMinutes(20)), 15, 0);
        assertEquals(1, run(later));
        TransactionTrace timedOut = trace("TX-TO-1");
        assertEquals("TIMED_OUT", timedOut.getStatus());
        assertTrue(timedOut.getFailureReason().contains("15 minutes"));
        List<AlertEvent> alerts = timeoutAlerts();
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
        TraceTimeoutService off = timeouts(Clock.offset(clock, Duration.ofDays(1)), 0, 0);
        assertEquals(0, run(off));
    }

    @Test
    @DisplayName("Back-filled transactions time out for review without an alert; live ones raise the HIGH alert")
    void onlyLiveStallsAlert() {
        ingest("2026-10-01 10:00:00.000 | INFO | nib-superapp-srv01 | TransferService | TX-OLD-1 | - | - | 10.00 | started", "PIPE_DELIMITED", "nib-superapp-srv01", true);
        String now = LocalDateTime.now(clock).minusMinutes(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"));
        ingest("[" + now + "] [INFO] [nib-wso2-esb01] [Mediator] <TransactionId>TX-LIVE-1</TransactionId><Message>forwarded</Message>",
            "XML_BRACKETED", "nib-wso2-esb01", true);

        assertEquals(2, run(timeouts(Clock.offset(clock, Duration.ofMinutes(20)), 15, 15)));
        assertEquals("TIMED_OUT", trace("TX-OLD-1").getStatus(), "historical transactions are still marked for review");
        assertEquals("TIMED_OUT", trace("TX-LIVE-1").getStatus());
        List<AlertEvent> alerts = timeoutAlerts();
        assertEquals(1, alerts.size(), "only the live transaction raises an alert");
        assertEquals("TIMEOUT:nib-wso2-esb01", alerts.get(0).getRuleKey());
        assertEquals("TX-LIVE-1", alerts.get(0).getTransactionId());
    }

    @Test
    @DisplayName("An error message longer than the hop column is clipped, never a reason to drop the entry")
    void longErrorMessageIsStored() throws Exception {
        String detail = "Upstream gateway refused the transfer: " + "status detail ".repeat(150);
        String content = "2026-10-01 10:00:00.000 | INFO | nib-superapp-srv01 | TransferService | TX-LONG-1 | - | - | 10.00 | started\n"
            + "2026-10-01 10:00:01.000 | ERROR | nib-superapp-srv01 | TransferService | TX-LONG-1 | - | - | 10.00 | " + detail + "\n";
        JsonNode job = uploadAndWait(new MockMultipartFile("file", "long-error.log", "text/plain", content.getBytes(StandardCharsets.UTF_8)),
            "nib-superapp-srv01", "emeliya");

        assertEquals("COMPLETED", job.get("status").asText());
        assertEquals(2, job.get("ingestedCount").asLong());
        assertEquals(0, job.get("skippedCount").asLong(), "no entry is lost to a column size");
        TransactionTrace t = trace("TX-LONG-1");
        assertEquals("FAILED", t.getStatus());
        assertEquals(TransactionHop.ERROR_MESSAGE_LENGTH, t.getHops().get(0).getErrorMessage().length());
        assertTrue(t.getHops().get(0).getErrorMessage().startsWith("Upstream gateway refused the transfer"));
    }
}
