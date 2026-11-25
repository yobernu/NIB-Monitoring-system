package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.entity.LogLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static com.nibbank.monitor.service.parser.ParserFixtures.node;
import static com.nibbank.monitor.service.parser.ParserFixtures.rec;
import static org.junit.jupiter.api.Assertions.*;

/** FR-1.3 — T24 core structured text: {@code time [LEVEL]? [thread]? host? Component(: | - )message}. */
class T24LogParserTest {

    private final T24LogParser parser = new T24LogParser();
    private final NodeContext t24 = new NodeContext("nib-t24-core01", "10.10.30.5", "STRUCTURED_TEXT",
        ParserFixtures.ZONE, ParserFixtures.ZONE, "T24_CORE", null, 4, true, null);

    private ParsedLogResult parsed(String text) {
        ParseOutcome o = parser.parse(rec(text), t24);
        assertTrue(o.isParsed(), () -> "expected parsed, got " + o.skipReason());
        return o.result();
    }

    @Test
    @DisplayName("Bracketed level, host and component; references, account and amount from the message")
    void fullLine() {
        ParsedLogResult r = parsed("2026-10-01 10:15:30.550 [INFO] nib-t24-core01 T24PostingService: TX-NIB-10001 Account 700012345678 debited 2500.00 ETB ledger updated");
        assertEquals(LocalDateTime.of(2026, 10, 1, 10, 15, 30, 550_000_000), r.getTimestamp());
        assertEquals(LogLevel.INFO, r.getLogLevel());
        assertEquals("T24PostingService", r.getServiceName());
        assertEquals("TX-NIB-10001", r.getTransactionId());
        assertEquals("700012345678", r.getAccountNumber());
        assertEquals(0, new BigDecimal("2500.00").compareTo(r.getAmount()));
        assertEquals("TX-NIB-10001 Account 700012345678 debited 2500.00 ETB ledger updated", r.getMessage());
    }

    @Test
    @DisplayName("FT references (with ;n history suffix) are the cross-system key")
    void ftReference() {
        assertEquals("FT26208HRF1H", parsed("2026-10-01 10:00:00,100 WARN [pool-3-thread-7] FUNDS.TRANSFER - Override raised for FT26208HRF1H;1").getTransactionId());
    }

    @Test
    @DisplayName("Bare/lower-case levels, threads, ISO 'T' and offsets are accepted; no level means INFO")
    void variants() {
        assertEquals(LogLevel.WARN, parsed("2026-10-01T10:00:00.123 warning [main] OFS.Processor: queue depth 120").getLogLevel());
        assertEquals(LogLevel.ERROR, parsed("2026-10-01 10:00:00 SEVERE 10.10.30.5 TAFJ.Runtime: lock timeout").getLogLevel());
        assertEquals(LogLevel.CRITICAL, parsed("2026-10-01 10:00:00 [FATAL] COB.Batch - job aborted").getLogLevel());
        ParsedLogResult noLevel = parsed("2026-10-01 10:00:00 HikariCP: pool healthy");
        assertEquals(LogLevel.INFO, noLevel.getLogLevel());
        assertNull(noLevel.getRawLevel());
        assertEquals(LocalDateTime.of(2026, 10, 1, 10, 0), parsed("2026-10-01T07:00:00Z [INFO] OFS.Processor: utc stamp").getTimestamp());
    }

    @Test
    @DisplayName("A host token is never used for attribution and may differ from the node name")
    void otherHostName() {
        ParsedLogResult r = parsed("2026-10-01 10:00:00 [INFO] t24-app-02.nib.local AA.Arrangement: created");
        assertEquals("AA.Arrangement", r.getServiceName());
        assertNull(r.getServerName());
    }

    @Test
    @DisplayName("Java stack trace continuation goes to exception details")
    void stackTrace() {
        ParsedLogResult r = parsed("2026-10-01 10:00:00 [ERROR] TAFJ.Runtime: posting failed\njava.lang.IllegalStateException: record locked\n\tat com.temenos.tafj.Runtime.lock(Runtime.java:42)");
        assertEquals("posting failed", r.getMessage());
        assertTrue(r.getExceptionDetails().startsWith("java.lang.IllegalStateException"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "2026-10-01 10:00:00 [INFO] Posting failed for this account",
        "free text without any time stamp",
        "2026-10-01 10:00:00"
    })
    @DisplayName("FR-1.3: lines without a component are skipped, not stored with an invented service")
    void unstructuredIsSkipped(String line) {
        assertEquals(ParseOutcome.UNRECOGNISED_FORMAT, parser.parse(rec(line), t24).skipReason());
    }

    @Test
    @DisplayName("FR-2.2: an impossible date is skipped (never 'now')")
    void badDate() {
        assertEquals(ParseOutcome.UNPARSEABLE_TIMESTAMP, parser.parse(rec("2026-02-30 10:00:00 [INFO] X: y"), t24).skipReason());
    }

    @Test
    void entryStartIsTimestampLed() {
        assertTrue(parser.isEntryStart("2026-10-01 10:00:00 [INFO] X: y"));
        assertFalse(parser.isEntryStart("\tat com.temenos.Foo.bar(Foo.java:1)"));
        assertFalse(parser.isEntryStart(null));
    }
}
