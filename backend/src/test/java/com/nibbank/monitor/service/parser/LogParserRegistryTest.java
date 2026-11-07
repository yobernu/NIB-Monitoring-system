package com.nibbank.monitor.service.parser;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** FR-1.3 — strategy selection / precedence. */
class LogParserRegistryTest {

    private final LogParserRegistry registry =
        new LogParserRegistry(new PipeDelimitedParser(), new XmlBracketedParser(), new StandardLogParser());

    @Test
    void pipeLineIsRoutedToPipeParser() {
        ParsedLogResult r = registry.parseLogLine(
            "2026-10-01 10:00:00 | INFO | nib-superapp-srv01 | Svc | TX-1 | +251911000001 | 700000000001 | 1.00 | ok",
            "STANDARD", "x");
        assertEquals("SUPERAPP", r.getChannel());
        assertEquals("TX-1", r.getTransactionId());
    }

    @Test
    void bracketedLineIsRoutedToXmlParser() {
        ParsedLogResult r = registry.parseLogLine(
            "[2026-10-01 10:00:00] [INFO] [nib-wso2-esb01] [Svc] <TransactionId>TX-2</TransactionId>",
            "XML_BRACKETED", "x");
        assertEquals("WSO2_ESB", r.getChannel());
        assertEquals("TX-2", r.getTransactionId());
    }

    @Test
    void plainLineFallsBackToStandardParser() {
        ParsedLogResult r = registry.parseLogLine(
            "2026-10-01 10:00:00 [INFO] nib-t24-core01 Core: TX-3 ok", "STRUCTURED_TEXT", "nib-t24-core01");
        assertEquals("T24_CORE", r.getChannel());
        assertEquals("TX-3", r.getTransactionId());
    }

    @Test
    void nullBlankAndNoiseReturnNull() {
        assertNull(registry.parseLogLine(null, "STANDARD", "x"));
        assertNull(registry.parseLogLine("   ", "STANDARD", "x"));
        assertNull(registry.parseLogLine("   at System.Net.Http.HttpClient.SendAsync()", "STANDARD", "x"));
    }

    @Test
    void fragmentOnPipeServerIsNotAbsorbedByStandardParser() {
        // A continuation fragment from a PIPE_DELIMITED server should not become a bogus log entry
        assertNull(registry.parseLogLine("continuation fragment without pipes", "PIPE_DELIMITED", "nib-superapp-srv01"));
    }
}
