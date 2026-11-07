package com.nibbank.monitor.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Masks customer PII (FR-4.1 / NFR-1.4).
 * <ul>
 *   <li>Structured fields: {@link #maskPhone}, {@link #maskAccount}, {@link #maskName}.</li>
 *   <li>Free text (log messages, raw lines, exception text, remarks, alert descriptions):
 *       {@link #maskText} finds Ethiopian phone numbers and 10–16 digit account numbers anywhere
 *       in the text (plain, XML or JSON) and masks them in place.</li>
 * </ul>
 * Masking is deliberately conservative: an occasional false positive (e.g. a long numeric id)
 * is masked, never the other way round.
 */
public final class PiiMasker {

    /** +2519XXXXXXXX, 2517XXXXXXXX, 09XXXXXXXX, 07XXXXXXXX — not embedded in a longer digit run. */
    private static final Pattern PHONE_IN_TEXT = Pattern.compile("(?<![\\d+])(\\+?251[79]\\d{8}|0[79]\\d{8})(?!\\d)");

    /** Account-like digit runs (10–16 digits) not part of a decimal number (e.g. an amount) or a longer run. */
    private static final Pattern ACCOUNT_IN_TEXT = Pattern.compile("(?<![\\d.,])(\\d{10,16})(?!\\d|[.,]\\d)");

    private PiiMasker() {
    }

    /**
     * International format keeps the country code and operator digit ({@code +2519****3344}, as in RAD FR-4.1);
     * local format keeps only the trunk prefix ({@code 09****3344}). At least four digits are always hidden.
     */
    public static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) return null;
        String trimmed = phone.trim();
        if (trimmed.length() <= 8) return "****";
        String last4 = trimmed.substring(trimmed.length() - 4);
        if (trimmed.startsWith("+251")) return trimmed.substring(0, 5) + "****" + last4;
        if (trimmed.startsWith("251")) return trimmed.substring(0, 4) + "****" + last4;
        return trimmed.substring(0, 2) + "****" + last4;
    }

    public static String maskAccount(String account) {
        if (account == null || account.isBlank()) return null;
        String trimmed = account.trim();
        if (trimmed.length() <= 6) return "****";
        return trimmed.substring(0, 4) + "****" + trimmed.substring(trimmed.length() - 4);
    }

    /** "Abebe Kebede" -> "A**** K*****". */
    public static String maskName(String name) {
        if (name == null || name.isBlank()) return null;
        StringBuilder sb = new StringBuilder();
        for (String part : name.trim().split("\\s+")) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(part.charAt(0)).append("*".repeat(Math.max(1, part.length() - 1)));
        }
        return sb.toString();
    }

    public static String maskText(String text) {
        if (text == null || text.isEmpty()) return text;
        String phonesMasked = replace(PHONE_IN_TEXT, text, true);
        return replace(ACCOUNT_IN_TEXT, phonesMasked, false);
    }

    private static String replace(Pattern pattern, String input, boolean phone) {
        Matcher m = pattern.matcher(input);
        if (!m.find()) return input;
        m.reset();
        StringBuilder out = new StringBuilder(input.length());
        while (m.find()) {
            String masked = phone ? maskPhone(m.group(1)) : maskAccount(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(masked));
        }
        m.appendTail(out);
        return out.toString();
    }
}
