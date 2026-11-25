package com.nibbank.monitor.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Irreversibly blanks credentials that source systems sometimes write into their logs (password, PIN, OTP,
 * CVV, API keys, tokens, client secrets, Authorization headers), in {@code key=value}, {@code key: value},
 * JSON ({@code "password": "..."}) and XML ({@code <password>...</password>}) form, before anything is stored.
 * Prose such as "password reset requested" has no value and is left alone.
 */
public final class SecretRedactor {

    public static final String MASK = "[REDACTED]";

    public record Result(String text, int redactions) {
    }

    private static final String KEYS = "password|passwd|pwd|passcode|secret|client[_-]?secret|api[_-]?key|apikey|"
        + "access[_-]?token|refresh[_-]?token|auth[_-]?token|token|pin|otp|cvv|cvc|cvv2";

    /** {@code key = "quoted value"} / {@code "key": "value"}. */
    private static final Pattern QUOTED = Pattern.compile(
        "(?i)(\\b(?:" + KEYS + ")\\b\"?\\s*[:=]\\s*\")([^\"]*)(\")");
    /** {@code key=value} / {@code key: value} (unquoted, up to a delimiter). */
    private static final Pattern UNQUOTED = Pattern.compile(
        "(?i)(\\b(?:" + KEYS + ")\\b\\s*[:=]\\s*)(?![\"\\s]|\\[REDACTED])([^\\s,;&<>}\\]\"']+)");
    /** {@code <password>value</password>}, also namespaced ({@code <ns:Pin>}). */
    private static final Pattern XML = Pattern.compile(
        "(?i)(<(?:[A-Za-z0-9_]+:)?(" + KEYS + ")>)([^<]*)(</(?:[A-Za-z0-9_]+:)?\\2>)");
    private static final Pattern AUTHORIZATION = Pattern.compile(
        "(?i)(\\bauthorization\"?\\s*[:=]\\s*\"?(?:bearer|basic)\\s+)([A-Za-z0-9._~+/=-]+)");

    private SecretRedactor() {
    }

    public static Result redact(String text) {
        if (text == null || text.isEmpty()) {
            return new Result(text, 0);
        }
        int[] count = {0};
        String out = replace(AUTHORIZATION, text, 2, count);
        out = replace(XML, out, 3, count);
        out = replace(QUOTED, out, 2, count);
        out = replace(UNQUOTED, out, 2, count);
        return new Result(out, count[0]);
    }

    private static String replace(Pattern pattern, String input, int valueGroup, int[] count) {
        Matcher m = pattern.matcher(input);
        StringBuilder sb = new StringBuilder(input.length());
        int last = 0;
        while (m.find()) {
            if (MASK.equals(m.group(valueGroup)) || m.group(valueGroup).isEmpty()) {
                continue;
            }
            sb.append(input, last, m.start(valueGroup)).append(MASK);
            last = m.end(valueGroup);
            count[0]++;
        }
        if (last == 0) {
            return input;
        }
        return sb.append(input, last, input.length()).toString();
    }
}
