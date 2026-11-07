package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.entity.LogLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/** FR-1.3 — SuperApp pipe-delimited strategy. */
class PipeDelimitedParserTest {

    private final PipeDelimitedParser parser = new PipeDelimitedParser();

    @Test
    @DisplayName("Full 9-field transactional line maps every field")
    void parsesFullTransactionalLine() {
        String line = "2026-10-01 10:15:30.100 | INFO | nib-superapp-srv01 | TransferService | TX-NIB-10001 | +251911223344 | 700012345678 | 2500.00 | Customer initiated interbank transfer";

        ParsedLogResult r = parser.parse(line, "fallback-srv");

        assertNotNull(r);
        assertEquals(LocalDateTime.of(2026, 10, 1, 10, 15, 30, 100_000_000), r.getTimestamp());
        assertEquals(LogLevel.INFO, r.getLogLevel());
        assertEquals("nib-superapp-srv01", r.getServerName());
        assertEquals("TransferService", r.getServiceName());
        assertEquals("TX-NIB-10001", r.getTransactionId());
        assertEquals("+251911223344", r.getPhoneNumber());
        assertEquals("700012345678", r.getAccountNumber());
        assertEquals(0, new BigDecimal("2500.00").compareTo(r.getAmount()));
        assertEquals("Customer initiated interbank transfer", r.getMessage());
        assertNull(r.getExceptionDetails());
        assertEquals("SUPERAPP", r.getChannel());
        assertEquals(line, r.getRawLog(), "raw line must be preserved verbatim");
    }

    @Test
    @DisplayName("10th field is captured as exception details")
    void parsesExceptionField() {
        String line = "2026-10-01 10:18:25.500 | ERROR | nib-superapp-srv01 | InstantPaymentService | TX-NIB-10004 | +251944556677 | 700077889900 | 15000.00 | Downstream gateway timeout | DownstreamGatewayTimeoutException: WSO2 ESB timed out after 5000ms";

        ParsedLogResult r = parser.parse(line, null);

        assertEquals(LogLevel.ERROR, r.getLogLevel());
        assertEquals("Downstream gateway timeout", r.getMessage());
        assertEquals("DownstreamGatewayTimeoutException: WSO2 ESB timed out after 5000ms", r.getExceptionDetails());
    }

    @Test
    @DisplayName("Infrastructure line (no TX/phone/account) yields null financial attributes")
    void parsesInfrastructureLineWithNullableAttributes() {
        String line = "2026-10-01 10:00:00.100 | INFO | nib-superapp-srv01 | HealthCheckService | System heartbeat OK - Memory: 42% utilized | Status: 200";

        ParsedLogResult r = parser.parse(line, null);

        assertNotNull(r);
        assertEquals("HealthCheckService", r.getServiceName());
        assertNull(r.getTransactionId());
        assertNull(r.getPhoneNumber());
        assertNull(r.getAccountNumber());
        assertNull(r.getAmount());
        assertEquals("System heartbeat OK - Memory: 42% utilized | Status: 200", r.getMessage());
    }

    @Test
    @DisplayName("'-' placeholders become null, not the literal dash")
    void dashPlaceholdersBecomeNull() {
        String line = "2026-10-01 10:00:00 | WARN | nib-superapp-srv01 | AuthService | - | - | - | - | Login throttled";

        ParsedLogResult r = parser.parse(line, null);

        assertNull(r.getTransactionId());
        assertNull(r.getPhoneNumber());
        assertNull(r.getAccountNumber());
        assertNull(r.getAmount());
        assertEquals(LogLevel.WARN, r.getLogLevel());
    }

    @Test
    @DisplayName(".NET NLog format: TIME | EVENT_ID | LEVEL | LOGGER | MESSAGE")
    void parsesNlogEventFormat() {
        String line = "2026-10-01 10:00:00.1234 | 1001 | ERROR | Nib.Api.TransferController | Transfer TX-NLOG-77 failed for 0911223344";

        ParsedLogResult r = parser.parse(line, "nib-superapp-srv01");

        assertEquals(LogLevel.ERROR, r.getLogLevel());
        assertEquals("nib-superapp-srv01", r.getServerName());
        assertEquals("Nib.Api.TransferController", r.getServiceName());
        assertEquals("TX-NLOG-77", r.getTransactionId(), "TX id should be extracted from the message");
        assertEquals("0911223344", r.getPhoneNumber(), "phone should be extracted from the message");
    }

    @Test
    @DisplayName("Amount with currency text is normalised to a number")
    void amountWithCurrencyText() {
        String line = "2026-10-01 10:00:00 | INFO | nib-superapp-srv01 | Svc | TX-1 | +251911000001 | 700000000001 | ETB 750.50 | ok";
        assertEquals(0, new BigDecimal("750.50").compareTo(parser.parse(line, null).getAmount()));
    }

    @Test
    @DisplayName("Garbage amount does not throw; amount is null")
    void garbageAmountIsNull() {
        String line = "2026-10-01 10:00:00 | INFO | nib-superapp-srv01 | Svc | TX-1 | +251911000001 | 700000000001 | N/A | ok";
        assertNull(parser.parse(line, null).getAmount());
    }

    @ParameterizedTest(name = "level ''{0}'' -> {1}")
    @CsvSource({
        "INFO,INFO", "info,INFO", "WARN,WARN", "WARNING,WARN", "ERROR,ERROR",
        "CRITICAL,CRITICAL", "FATAL,CRITICAL", "DEBUG,INFO", "TRACE,INFO", "FAILURE,ERROR"
    })
    void logLevelNormalisation(String raw, LogLevel expected) {
        String line = "2026-10-01 10:00:00 | " + raw + " | nib-superapp-srv01 | Svc | message text";
        assertEquals(expected, parser.parse(line, null).getLogLevel());
    }

    @Test
    @DisplayName("Unparseable timestamp falls back to 'now' instead of failing the line")
    void badTimestampFallsBackToNow() {
        LocalDateTime before = LocalDateTime.now().minusSeconds(1);
        ParsedLogResult r = parser.parse("not-a-date | INFO | nib-superapp-srv01 | Svc | message", null);
        assertNotNull(r);
        assertTrue(r.getTimestamp().isAfter(before));
    }

    @Test
    @DisplayName("Blank server column falls back to the upload's target server")
    void blankServerUsesFallback() {
        ParsedLogResult r = parser.parse("2026-10-01 10:00:00 | INFO |  | Svc | message", "nib-superapp-srv01");
        assertEquals("nib-superapp-srv01", r.getServerName());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "only | two pipes | here", "no pipes at all"})
    void supportsRejectsNonPipeLines(String line) {
        assertFalse(parser.supports(line, "PIPE_DELIMITED"));
    }

    @Test
    void supportsRejectsInfrastructureNoiseEvenIfPipeDelimited() {
        assertFalse(parser.supports("2026-10-01 | INFO | srv | Microsoft.EntityFrameworkCore | Executed DbCommand (3ms)", "PIPE_DELIMITED"));
    }

    @Test
    void parseReturnsNullForTooFewTokens() {
        assertNull(parser.parse("a | b | c", null));
        assertNull(parser.parse("", null));
        assertNull(parser.parse(null, null));
    }

    @Test
    @DisplayName("Extremely long message is parsed without error")
    void veryLongMessage() {
        String longMsg = "x".repeat(100_000);
        ParsedLogResult r = parser.parse("2026-10-01 10:00:00 | INFO | nib-superapp-srv01 | Svc | " + longMsg, null);
        assertEquals(longMsg, r.getMessage());
    }
}
