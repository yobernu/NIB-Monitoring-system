package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.entity.LogLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static com.nibbank.monitor.service.parser.ParserFixtures.node;
import static com.nibbank.monitor.service.parser.ParserFixtures.rec;
import static org.junit.jupiter.api.Assertions.*;

/** FR-1.3 — SuperApp pipe-delimited strategy (NiB and NLog layouts). */
class PipeDelimitedParserTest {

    private final PipeDelimitedParser parser = new PipeDelimitedParser();
    private final NodeContext superapp = node("nib-superapp-srv01", "PIPE_DELIMITED");

    private ParsedLogResult parsed(String text) {
        ParseOutcome o = parser.parse(rec(text), superapp);
        assertTrue(o.isParsed(), () -> "expected parsed, got " + o.skipReason());
        return o.result();
    }

    @Test
    @DisplayName("Full 9-field transactional line maps every field")
    void parsesFullTransactionalLine() {
        String line = "2026-10-01 10:15:30.100 | INFO | nib-superapp-srv01 | TransferService | TX-NIB-10001 | +251911223344 | 700012345678 | 2500.00 | Customer initiated interbank transfer";

        ParsedLogResult r = parsed(line);

        assertEquals(LocalDateTime.of(2026, 10, 1, 10, 15, 30, 100_000_000), r.getTimestamp());
        assertEquals(LogLevel.INFO, r.getLogLevel());
        assertEquals("INFO", r.getRawLevel());
        assertEquals("TransferService", r.getServiceName());
        assertEquals("TX-NIB-10001", r.getTransactionId());
        assertEquals("+251911223344", r.getPhoneNumber());
        assertEquals("700012345678", r.getAccountNumber());
        assertEquals(0, new BigDecimal("2500.00").compareTo(r.getAmount()));
        assertEquals("Customer initiated interbank transfer", r.getMessage());
        assertNull(r.getExceptionDetails());
        assertNull(r.getCurrency(), "no currency is invented");
        assertNull(r.getServerName(), "attribution comes from the node, not from the line");
        assertEquals(line, r.getRawLog(), "raw entry is preserved verbatim");
    }

    @Test
    @DisplayName("10th field is captured as exception details")
    void parsesExceptionField() {
        ParsedLogResult r = parsed("2026-10-01 10:18:25.500 | ERROR | nib-superapp-srv01 | InstantPaymentService | TX-NIB-10004 | +251944556677 | 700077889900 | 15000.00 | Downstream gateway timeout | DownstreamGatewayTimeoutException: WSO2 ESB timed out after 5000ms");
        assertEquals(LogLevel.ERROR, r.getLogLevel());
        assertEquals("Downstream gateway timeout", r.getMessage());
        assertEquals("DownstreamGatewayTimeoutException: WSO2 ESB timed out after 5000ms", r.getExceptionDetails());
    }

    @Test
    @DisplayName("Infrastructure line (fewer than 9 fields) keeps the rest as message, no financial attributes")
    void parsesInfrastructureLine() {
        ParsedLogResult r = parsed("2026-10-01 10:00:00.100 | INFO | nib-superapp-srv01 | HealthCheckService | System heartbeat OK - Memory: 42% utilized | Status: 200");
        assertEquals("HealthCheckService", r.getServiceName());
        assertNull(r.getTransactionId());
        assertNull(r.getAccountNumber());
        assertNull(r.getAmount());
        assertEquals("System heartbeat OK - Memory: 42% utilized | Status: 200", r.getMessage());
    }

    @Test
    @DisplayName("'-' placeholders become null, not the literal dash")
    void dashPlaceholdersBecomeNull() {
        ParsedLogResult r = parsed("2026-10-01 10:00:00 | WARN | nib-superapp-srv01 | AuthService | - | - | - | - | Login throttled");
        assertNull(r.getTransactionId());
        assertNull(r.getPhoneNumber());
        assertNull(r.getAccountNumber());
        assertNull(r.getAmount());
        assertEquals(LogLevel.WARN, r.getLogLevel());
    }

    @Test
    @DisplayName("NLog layout: TIME | EVENT_ID | LEVEL | LOGGER | MESSAGE, references extracted from the message")
    void parsesNlogEventFormat() {
        ParsedLogResult r = parsed("2026-10-01 10:00:00.1234 | 1001 | ERROR | Nib.Api.TransferController | Transfer TX-NLOG-77 failed for 0911223344");
        assertEquals(LogLevel.ERROR, r.getLogLevel());
        assertEquals("Nib.Api.TransferController", r.getServiceName());
        assertEquals("TX-NLOG-77", r.getTransactionId());
        assertEquals("0911223344", r.getPhoneNumber());
        assertEquals(LocalDateTime.of(2026, 10, 1, 10, 0, 0, 123_400_000), r.getTimestamp());
    }

    @Test
    @DisplayName("NLog multi-line entry: JSON payload on continuation lines gives the FT reference and result code")
    void nlogContinuationPayload() {
        String entry = "2026-10-01 10:00:00.5000|12|ERROR|Nib.Payments.P2P|P2P transfer response\n"
            + "{\n  \"requestId\": \"FT26274ABC12\",\n  \"resultCode\": \"ACSC\",\n  \"amount\": \"1,250.00\"\n}";
        ParsedLogResult r = parsed(entry);
        assertEquals("FT26274ABC12", r.getTransactionId());
        assertEquals("ACSC", r.getResponseCode());
        assertEquals(0, new BigDecimal("1250.00").compareTo(r.getAmount()));
        assertTrue(r.getMessage().startsWith("P2P transfer response\n{"), "the payload belongs to the message");
        assertNull(r.getExceptionDetails());
    }

    @Test
    @DisplayName("A stack trace on continuation lines goes to exception details, not the message")
    void stackTraceContinuation() {
        String entry = "2026-10-01 10:00:00.5000|13|ERROR|Nib.Payments.Gateway|Call to core failed\n"
            + "System.Net.Http.HttpRequestException: Connection refused\n"
            + "   at System.Net.Http.HttpConnectionPool.ConnectAsync()\n"
            + "--- End of stack trace from previous location ---";
        ParsedLogResult r = parsed(entry);
        assertEquals("Call to core failed", r.getMessage());
        assertTrue(r.getExceptionDetails().startsWith("System.Net.Http.HttpRequestException"));
        assertTrue(r.getExceptionDetails().contains("End of stack trace"));
    }

    @Test
    @DisplayName("Negative and thousand-separated amounts keep their value")
    void amounts() {
        assertEquals(0, new BigDecimal("-750.50").compareTo(parsed("2026-10-01 10:00:00 | INFO | s | Svc | TX-1 | - | - | -750.50 | reversal").getAmount()));
        assertEquals(0, new BigDecimal("1250000.00").compareTo(parsed("2026-10-01 10:00:00 | INFO | s | Svc | TX-1 | - | - | 1,250,000.00 | ok").getAmount()));
        assertNull(parsed("2026-10-01 10:00:00 | INFO | s | Svc | TX-1 | - | - | N/A | ok").getAmount(), "garbage amount is null");
    }

    @ParameterizedTest(name = "level ''{0}'' -> {1}")
    @CsvSource({"INFO,INFO", "info,INFO", "WARN,WARN", "WARNING,WARN", "ERROR,ERROR", "CRITICAL,CRITICAL",
        "FATAL,CRITICAL", "DEBUG,INFO", "TRACE,INFO"})
    void logLevelNormalisation(String raw, LogLevel expected) {
        ParsedLogResult r = parsed("2026-10-01 10:00:00 | " + raw + " | srv | Svc | message text");
        assertEquals(expected, r.getLogLevel());
        assertEquals(raw.toUpperCase(), r.getRawLevel(), "the source level is kept for per-node minimum levels");
    }

    @Test
    @DisplayName("FR-2.2: an unparseable timestamp skips the entry (never 'now')")
    void badTimestampIsSkipped() {
        ParseOutcome o = parser.parse(rec("2026-13-45 99:00:00 | INFO | srv | Svc | message"), superapp);
        assertFalse(o.isParsed());
        assertEquals(ParseOutcome.UNPARSEABLE_TIMESTAMP, o.skipReason());
    }

    @ParameterizedTest
    @ValueSource(strings = {"a | b | c", "2026-10-01 10:00:00 | NOTALEVEL | srv | Svc | x", "2026-10-01 10:00:00 no pipes at all"})
    @DisplayName("FR-1.3: lines in another shape are skipped, not guessed")
    void unrecognisedShapesAreSkipped(String line) {
        ParseOutcome o = parser.parse(rec(line), superapp);
        assertFalse(o.isParsed());
    }

    @Test
    @DisplayName("Offsets: a time stamp with an offset is converted into the application zone")
    void offsetTimestampIsConverted() {
        NodeContext utcNode = new NodeContext("n", null, "PIPE_DELIMITED", ZoneId.of("UTC"), ParserFixtures.ZONE, null, null, null, false, null);
        ParsedLogResult r = parser.parse(rec("2026-10-01 07:00:00 | INFO | srv | Svc | zone-less, node in UTC"), utcNode).result();
        assertEquals(LocalDateTime.of(2026, 10, 1, 10, 0), r.getTimestamp(), "UTC 07:00 = Addis Ababa 10:00");
    }

    @Test
    @DisplayName("Extremely long message is parsed without error")
    void veryLongMessage() {
        String longMsg = "x".repeat(100_000);
        assertEquals(longMsg, parsed("2026-10-01 10:00:00 | INFO | srv | Svc | " + longMsg).getMessage());
    }
}
