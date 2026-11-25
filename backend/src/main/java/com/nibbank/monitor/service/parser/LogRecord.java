package com.nibbank.monitor.service.parser;

/**
 * One log entry as assembled from the file: the line that starts it plus the continuation lines that follow
 * (stack traces, pretty-printed JSON/XML payloads). Secrets are already redacted.
 *
 * @param firstLine  the entry-start line
 * @param text       the whole entry ({@code firstLine} + "\n" + continuation lines)
 * @param lineNumber physical line number of the entry's last line (1-based)
 * @param endOffset  byte offset just after the entry's last line — the commit / resume boundary
 * @param truncated  continuation lines beyond the configured limits were dropped
 */
public record LogRecord(String firstLine, String text, long lineNumber, long endOffset, boolean truncated) {

    public static LogRecord single(String line) {
        return new LogRecord(line, line, 1, 0, false);
    }

    /** The same entry with its text replaced (e.g. after secret redaction); the first line is re-derived. */
    public LogRecord withText(String newText) {
        int nl = newText.indexOf('\n');
        return new LogRecord(nl < 0 ? newText : newText.substring(0, nl), newText, lineNumber, endOffset, truncated);
    }

    /** The continuation part (everything after the first line), or "" when the entry is a single line. */
    public String continuation() {
        return text.length() > firstLine.length() ? text.substring(firstLine.length()).stripLeading() : "";
    }
}
