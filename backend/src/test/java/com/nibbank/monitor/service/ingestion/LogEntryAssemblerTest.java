package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.util.LogTimestamps;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/** Multi-line entries: stack traces and pretty-printed payloads stay with the line that starts them. */
class LogEntryAssemblerTest {

    private static final Predicate<String> START = l -> LogTimestamps.LEADING.matcher(l).lookingAt();

    private static List<LogEntryAssembler.Item> items(String content, int maxLines, int maxChars) throws IOException {
        LogEntryAssembler a = new LogEntryAssembler(
            new ByteLineReader(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8))), START, maxLines, maxChars);
        List<LogEntryAssembler.Item> out = new ArrayList<>();
        for (LogEntryAssembler.Item i; (i = a.next()) != null; ) {
            out.add(i);
        }
        return out;
    }

    @Test
    @DisplayName("Continuation lines join their entry; boundaries are the entry ends")
    void groupsContinuations() throws IOException {
        String content = "2026-10-01 10:00:00 A\r\n  at x.y()\r\n  at z()\r\n2026-10-01 10:00:01 B\r\n";
        List<LogEntryAssembler.Item> items = items(content, 1000, 256 * 1024);
        assertEquals(2, items.size());
        assertEquals("2026-10-01 10:00:00 A\n  at x.y()\n  at z()", items.get(0).record().text());
        assertEquals("2026-10-01 10:00:00 A", items.get(0).record().firstLine());
        assertEquals(3, items.get(0).lineNumber());
        assertEquals(content.indexOf("2026-10-01 10:00:01"), items.get(0).endOffset());
        assertEquals(content.length(), items.get(1).endOffset());
        assertEquals(4, items.get(1).lineNumber());
    }

    @Test
    @DisplayName("Lines before the first entry are orphans (counted, blank ones not)")
    void orphansBeforeFirstEntry() throws IOException {
        List<LogEntryAssembler.Item> items = items("cut-off tail\n\n  of an entry\n2026-10-01 10:00:00 A\n", 1000, 256 * 1024);
        assertNull(items.get(0).record());
        assertEquals(2, items.get(0).orphanLines());
        assertEquals(3, items.get(0).lineNumber());
        assertEquals("2026-10-01 10:00:00 A", items.get(1).record().text());
    }

    @Test
    @DisplayName("Entry limits: extra lines are consumed, the entry is marked truncated")
    void limits() throws IOException {
        StringBuilder sb = new StringBuilder("2026-10-01 10:00:00 big\n");
        for (int i = 0; i < 50; i++) {
            sb.append("  line ").append(i).append('\n');
        }
        sb.append("2026-10-01 10:00:01 next\n");
        List<LogEntryAssembler.Item> items = items(sb.toString(), 10, 256 * 1024);
        assertTrue(items.get(0).record().truncated());
        assertEquals(10, items.get(0).record().text().split("\n").length);
        assertEquals(51, items.get(0).lineNumber(), "all consumed lines are covered by the boundary");
        assertEquals("2026-10-01 10:00:01 next", items.get(1).record().text());
    }

    @Test
    @DisplayName("Control characters are stripped (log-injection safe), TAB kept")
    void sanitises() throws IOException {
        List<LogEntryAssembler.Item> items = items("2026-10-01 10:00:00 a\u0007b\tc\u001b[31m\n", 1000, 256 * 1024);
        assertEquals("2026-10-01 10:00:00 ab\tc[31m", items.get(0).record().text());
    }

    @Test
    @DisplayName("Large orphan runs are reported in batches (wrong-format files are detected early)")
    void orphanBatches() throws IOException {
        String content = "garbage\n".repeat(LogEntryAssembler.ORPHAN_BATCH + 3);
        List<LogEntryAssembler.Item> items = items(content, 1000, 256 * 1024);
        assertEquals(2, items.size());
        assertEquals(LogEntryAssembler.ORPHAN_BATCH, items.get(0).orphanLines());
        assertEquals(3, items.get(1).orphanLines());
        assertEquals(content.length(), items.get(1).endOffset());
    }
}
