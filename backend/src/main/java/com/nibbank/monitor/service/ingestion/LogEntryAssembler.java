package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.service.parser.LogRecord;

import java.io.IOException;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Groups physical lines into log entries: a line accepted by the format's {@code isEntryStart} begins an entry and
 * every following line that does not start one (stack frames, pretty-printed JSON / XML, SQL) belongs to it.
 * <p>
 * Items are returned in file order and each covers the bytes up to its {@code endOffset}, which is therefore a
 * safe commit / resume boundary. Lines before the first entry start (a file cut mid-entry, or not in this format)
 * are returned as orphan items so they can be counted as skipped; blank orphan lines are not counted.
 * <p>
 * Limits: an entry keeps at most {@code maxLines} lines and {@code maxChars} characters; the rest of its lines are
 * consumed and the entry is marked truncated.
 */
public final class LogEntryAssembler {

    public static final int DEFAULT_MAX_LINES = 1000;
    public static final int DEFAULT_MAX_CHARS = 256 * 1024;
    /** Orphan lines are reported in batches so a file in the wrong format is detected without reading all of it. */
    static final int ORPHAN_BATCH = 500;

    /** Control characters other than TAB, stripped to keep stored text printable and log-injection safe. */
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]");

    /**
     * @param record      the entry, or null for a batch of orphan lines
     * @param orphanLines non-blank orphan lines in this item
     */
    public record Item(LogRecord record, int orphanLines, long lineNumber, long endOffset) {
    }

    private final ByteLineReader reader;
    private final Predicate<String> isEntryStart;
    private final int maxLines;
    private final int maxChars;
    private ByteLineReader.Line pending;
    private String pendingText;
    private long truncatedEntries;

    public LogEntryAssembler(ByteLineReader reader, Predicate<String> isEntryStart, int maxLines, int maxChars) {
        this.reader = reader;
        this.isEntryStart = isEntryStart;
        this.maxLines = Math.max(1, maxLines);
        this.maxChars = Math.max(1024, maxChars);
    }

    public static String sanitize(String line) {
        if (line == null) {
            return null;
        }
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if ((c < 0x20 && c != '\t') || c == 0x7F) {
                return CONTROL_CHARS.matcher(line).replaceAll("");
            }
        }
        return line;
    }

    /** Next item, or null at the end of the stream. */
    public Item next() throws IOException {
        int orphans = 0;
        long orphanLine = -1;
        long orphanEnd = -1;
        while (pending == null) {
            ByteLineReader.Line l = reader.next();
            if (l == null) {
                return orphanLine < 0 ? null : new Item(null, orphans, orphanLine, orphanEnd);
            }
            String text = sanitize(l.text());
            if (isEntryStart.test(text)) {
                pending = l;
                pendingText = text;
                break;
            }
            if (!text.isBlank()) {
                orphans++;
            }
            orphanLine = l.number();
            orphanEnd = l.endOffset();
            if (orphans >= ORPHAN_BATCH) {
                return new Item(null, orphans, orphanLine, orphanEnd);
            }
        }
        if (orphanLine >= 0) {
            return new Item(null, orphans, orphanLine, orphanEnd);
        }

        String first = pendingText.length() > maxChars ? pendingText.substring(0, maxChars) : pendingText;
        StringBuilder text = new StringBuilder(first);
        boolean truncated = pending.truncated() || first.length() < pendingText.length();
        long lineNo = pending.number();
        long end = pending.endOffset();
        int lines = 1;
        pending = null;
        pendingText = null;
        while (true) {
            ByteLineReader.Line l = reader.next();
            if (l == null) {
                break;
            }
            String t = sanitize(l.text());
            if (isEntryStart.test(t)) {
                pending = l;
                pendingText = t;
                break;
            }
            lineNo = l.number();
            end = l.endOffset();
            if (lines < maxLines && text.length() + 1 + t.length() <= maxChars) {
                text.append('\n').append(t);
                lines++;
                truncated |= l.truncated();
            } else {
                truncated = true;
            }
        }
        int keep = text.length();
        while (keep > first.length() && Character.isWhitespace(text.charAt(keep - 1))) {
            keep--;
        }
        text.setLength(keep);
        if (truncated) {
            truncatedEntries++;
        }
        return new Item(new LogRecord(first, text.toString(), lineNo, end, truncated), 0, lineNo, end);
    }

    public long truncatedEntries() {
        return truncatedEntries;
    }
}
