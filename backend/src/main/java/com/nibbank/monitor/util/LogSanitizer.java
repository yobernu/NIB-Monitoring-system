package com.nibbank.monitor.util;

/**
 * Neutralises user-controlled values before they are written to application logs
 * (prevents CR/LF log forging and keeps lines bounded).
 */
public final class LogSanitizer {

    private static final int MAX_LENGTH = 300;

    private LogSanitizer() {
    }

    public static String clean(String value) {
        if (value == null) {
            return "null";
        }
        String cleaned = value.replaceAll("[\\r\\n\\t\\u0000-\\u001F\\u007F]", "_");
        return cleaned.length() > MAX_LENGTH ? cleaned.substring(0, MAX_LENGTH) + "..." : cleaned;
    }
}
