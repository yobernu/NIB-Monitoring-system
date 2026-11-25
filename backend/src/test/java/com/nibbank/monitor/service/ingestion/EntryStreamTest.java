package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.service.parser.NodeContext;
import com.nibbank.monitor.service.parser.PipeDelimitedParser;
import com.nibbank.monitor.service.parser.T24LogParser;
import com.nibbank.monitor.service.parser.XmlBracketedParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The database-free pipeline: every entry stored, filtered or skipped exactly once; preflight; redaction. */
class EntryStreamTest {

    private static final ZoneId ZONE = ZoneId.of("Africa/Addis_Ababa");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-01T09:00:00Z"), ZONE); // 12:00 local

    private static NodeContext node(String format, String minLevel) {
        return new NodeContext("node-a", "10.0.0.1", format, ZONE, ZONE, "SUPERAPP", minLevel, 1, false, null);
    }

    private record Run(EntryStream stream, List<PreparedLine> stored) {
    }

    private static Run run(String content, NodeContext node, com.nibbank.monitor.service.parser.LogParser parser) throws IOException {
        EntryStream s = new EntryStream(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)), node, parser, CLOCK,
            EntryStream.Limits.defaults(), 0, 0, true);
        List<PreparedLine> stored = new ArrayList<>();
        while (s.advance()) {
            if (s.current() != null) {
                stored.add(s.current());
            }
        }
        return new Run(s, stored);
    }

    @Test
    @DisplayName("Accounting: stored + filtered + skipped = entries (+ orphan lines); position = file size")
    void accounting() throws IOException {
        String content = "orphan line\r\n"
            + "2026-10-01 10:00:00.1|1|INFO|Nib.Api|business event FT26274ABC12\r\n"
            + "2026-10-01 10:00:00.2|2|DEBUG|Microsoft.EntityFrameworkCore.Database.Command|Executed DbCommand (3ms)\r\n"
            + "SELECT \"t\".\"Id\" FROM \"Transfers\" AS \"t\"\r\n"
            + "2026-13-01 10:00:00.3|3|INFO|Nib.Api|bad month\r\n"
            + "2026-10-01 10:00:00.4|4|ERROR|Nib.Api|failure\r\n   at Nib.Api.Do()\r\n";
        Run r = run(content, node("PIPE_DELIMITED", null), new PipeDelimitedParser());
        assertEquals(2, r.stored().size());
        assertEquals(1, r.stream().filtered());
        assertEquals(2, r.stream().skipped(), "1 orphan line + 1 unparseable time stamp");
        assertEquals(4, r.stream().entries());
        assertEquals(content.getBytes(StandardCharsets.UTF_8).length, r.stream().endOffset());
        assertEquals(7, r.stream().lineNumber());
        assertEquals(1L, r.stream().skipReasons().get("UNPARSEABLE_TIMESTAMP"));
        assertEquals(1L, r.stream().skipReasons().get(EntryStream.ORPHAN_LINE));
        assertEquals("node-a", r.stored().get(0).toEntity(true).getServerName());
        assertEquals("SUPERAPP", r.stored().get(0).toEntity(true).getChannel());
        assertEquals("at Nib.Api.Do()", r.stored().get(1).toEntity(true).getExceptionDetails());
    }

    @Test
    @DisplayName("WARN and worse are never filtered, even from a noisy logger")
    void neverDropsWarnings() throws IOException {
        Run r = run("2026-10-01 10:00:00.1|1|ERROR|Microsoft.EntityFrameworkCore.Database.Command|Failed executing DbCommand\n",
            node("PIPE_DELIMITED", null), new PipeDelimitedParser());
        assertEquals(1, r.stored().size());
    }

    @Test
    @DisplayName("Per-node minimum level drops DEBUG (counted as filtered)")
    void minimumLevel() throws IOException {
        String content = "2026-10-01 10:00:00.1|1|DEBUG|Nib.Api|detail\n2026-10-01 10:00:00.2|2|INFO|Nib.Api|event\n";
        Run r = run(content, node("PIPE_DELIMITED", "INFO"), new PipeDelimitedParser());
        assertEquals(1, r.stored().size());
        assertEquals(1, r.stream().filtered());
    }

    @Test
    @DisplayName("Secrets are redacted before parsing and storage, and counted")
    void redaction() throws IOException {
        Run r = run("[2026-10-01 10:00:00,000]  INFO {Auth} - login user=svc password = s3cr3t!\n",
            node("XML_BRACKETED", null), new XmlBracketedParser());
        String raw = r.stored().get(0).toEntity(true).getRawLog();
        assertFalse(raw.contains("s3cr3t"));
        assertTrue(raw.contains("[REDACTED]"));
        assertEquals(1, r.stream().redacted());
    }

    @Test
    @DisplayName("Future-dated entries are stored and counted (wrong node time zone)")
    void futureDated() throws IOException {
        Run r = run("2026-10-01 13:00:00 [INFO] X: one hour ahead\n2026-10-01 11:59:00 [INFO] X: fine\n",
            node("STRUCTURED_TEXT", null), new T24LogParser());
        assertEquals(2, r.stored().size());
        assertEquals(1, r.stream().futureDated());
    }

    @Test
    @DisplayName("Preflight: a file in another format is rejected before anything is committed")
    void formatMismatch() {
        String pipeFile = "2026-10-01 10:00:00 | INFO | s | Svc | x\n".repeat(EntryStream.PREFLIGHT_ENTRIES + 5);
        FormatMismatchException e = assertThrows(FormatMismatchException.class,
            () -> run(pipeFile, node("STRUCTURED_TEXT", null), new T24LogParser()));
        assertEquals(FormatMismatchException.FORMAT_MISMATCH, e.reasonCode());

        String noEntryStarts = "no time stamps here\n".repeat(EntryStream.PREFLIGHT_LINES + 1);
        assertThrows(FormatMismatchException.class, () -> run(noEntryStarts, node("PIPE_DELIMITED", null), new PipeDelimitedParser()));

        assertThrows(FormatMismatchException.class, () -> run("just one odd line\n", node("PIPE_DELIMITED", null), new PipeDelimitedParser()),
            "a small file with nothing readable is rejected too");
    }

    @Test
    @DisplayName("Blank-only input is not a mismatch")
    void blankFile() throws IOException {
        Run r = run("\n\n\n", node("PIPE_DELIMITED", null), new PipeDelimitedParser());
        assertTrue(r.stored().isEmpty());
        assertEquals(3, r.stream().lineNumber());
        assertEquals(0, r.stream().skipped());
    }
}
