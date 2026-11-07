package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.entity.LogLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/** FR-1.3 — Temenos T24 standard text strategy. */
class StandardLogParserTest {

    private final StandardLogParser parser = new StandardLogParser();

    @Test
    @DisplayName("T24 posting line (format used by /api/logs/simulate)")
    void parsesT24PostingLine() {
        String line = "2026-10-01 10:15:31.000 [INFO] nib-t24-core01 T24LivePosting: TX-LIVE-1234 Account 700012345678 debited 750.00 ETB ledger updated";

        ParsedLogResult r = parser.parse(line, "fallback");

        assertEquals(LocalDateTime.of(2026, 10, 1, 10, 15, 31), r.getTimestamp());
        assertEquals(LogLevel.INFO, r.getLogLevel());
        assertEquals("nib-t24-core01", r.getServerName());
        assertEquals("T24LivePosting", r.getServiceName());
        assertEquals("TX-LIVE-1234", r.getTransactionId());
        assertEquals("700012345678", r.getAccountNumber());
        assertEquals(0, new BigDecimal("750.00").compareTo(r.getAmount()));
        assertEquals("T24_CORE", r.getChannel());
    }

    @Test
    void extractsPhoneFromMessage() {
        String line = "2026-10-01 10:00:00 [WARN] nib-t24-core01 Notify: SMS to +251911223344 delayed";
        assertEquals("+251911223344", parser.parse(line, null).getPhoneNumber());
    }

    @Test
    void criticalAndFatalLevels() {
        assertEquals(LogLevel.CRITICAL, parser.parse("2026-10-01 10:00:00 [CRITICAL] nib-t24-core01 Core: ledger down", null).getLogLevel());
        assertEquals(LogLevel.CRITICAL, parser.parse("2026-10-01 10:00:00 [FATAL] nib-t24-core01 Core: ledger down", null).getLogLevel());
        assertEquals(LogLevel.ERROR, parser.parse("2026-10-01 10:00:00 [ERR] nib-t24-core01 Core: posting failed", null).getLogLevel());
    }

    @Test
    @DisplayName("Line that matches no structure is still captured (fault-tolerant parsing, NFR-3.3)")
    void unstructuredLineFallsBack() {
        ParsedLogResult r = parser.parse("free text without timestamp", "nib-t24-core01");
        assertNotNull(r);
        assertEquals(LogLevel.INFO, r.getLogLevel());
        assertEquals("nib-t24-core01", r.getServerName());
        assertEquals("free text without timestamp", r.getMessage());
    }

    @Test
    void supportsRefusesPipeFormatAndNoise() {
        assertFalse(parser.supports("anything", "PIPE_DELIMITED"));
        assertFalse(parser.supports("   at System.IO.File.Open()", "STANDARD"));
        assertFalse(parser.supports(null, "STANDARD"));
        assertTrue(parser.supports("2026-10-01 10:00:00 [INFO] srv Svc: ok", "STANDARD"));
    }

    @Test
    void nullOrBlankReturnsNull() {
        assertNull(parser.parse(null, "x"));
        assertNull(parser.parse("   ", "x"));
    }
}
