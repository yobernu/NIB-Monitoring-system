package com.nibbank.monitor.service.parser;

import java.util.Locale;
import java.util.regex.Pattern;

/** Pieces shared by the format parsers: message / stack-trace split of an entry body and token helpers. */
final class ParserSupport {

    /** First continuation line of a stack trace (.NET and Java): frames, "Caused by:", exception type names. */
    private static final Pattern STACK_START = Pattern.compile(
        "^\\s*(?:at\\s+[\\w$.<>`]+|Caused by:|--- End of|\\.\\.\\. \\d+ more"
            + "|[A-Za-z_$][\\w$]*(?:\\.[\\w$]+)+(?:Exception|Error|Throwable)\\b)");

    private ParserSupport() {
    }

    static boolean isStackTrace(String continuation) {
        return continuation != null && !continuation.isEmpty() && STACK_START.matcher(continuation).lookingAt();
    }

    /**
     * Sets message, exception details and payload fields from the header message (rest of the first line) and
     * the continuation lines. A stack trace goes to the exception details; any other continuation (JSON / XML
     * payload, SQL) belongs to the message.
     *
     * @param taggedMessageWins use a {@code <Message>} element of the payload as the message when there is one
     * @param unescape          HTML-unescape the stored message (WSO2 writes payloads as {@code &lt;...&gt;})
     */
    static void applyBody(ParsedLogResult r, String header, String continuation, boolean taggedMessageWins, boolean unescape) {
        String head = header == null ? "" : header.strip();
        String cont = continuation == null ? "" : continuation.strip();
        boolean stack = isStackTrace(cont);
        String all = cont.isEmpty() ? head : head + "\n" + cont;

        if (!taggedMessageWins) {
            r.setMessage("");
        }
        PayloadFieldExtractor.extract(all, r);

        if (!taggedMessageWins || r.getMessage() == null || r.getMessage().isBlank()) {
            String message = stack || cont.isEmpty() ? head : (head.isEmpty() ? cont : head + "\n" + cont);
            r.setMessage(unescape ? PayloadFieldExtractor.unescape(message) : message);
        }
        if (stack) {
            r.setExceptionDetails(r.getExceptionDetails() == null ? cont : r.getExceptionDetails() + "\n" + cont);
        }
    }

    /** null for blank and "-" (the formats' "no value" marker). */
    static String clean(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        return v.isEmpty() || "-".equals(v) ? null : v;
    }

    static String upper(String value) {
        return value == null ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    static String firstWord(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        int end = 0;
        while (end < text.length() && !Character.isWhitespace(text.charAt(end))) {
            end++;
        }
        return end == 0 ? null : text.substring(0, end);
    }
}
