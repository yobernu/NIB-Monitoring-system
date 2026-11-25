package com.nibbank.monitor.util;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Monetary amounts as written in logs: keeps the sign ({@code -12.50}, {@code (12.50)}, {@code 12.50-}), drops
 * currency letters and thousands separators ({@code ETB 1,234.50}), and accepts a decimal comma only in the
 * unambiguous form {@code 12,50}. Values that do not fit DECIMAL(18,2) yield empty instead of failing a write.
 */
public final class Amounts {

    private static final Pattern NUMBER = Pattern.compile("\\d+(\\.\\d+)?");
    private static final Pattern DECIMAL_COMMA = Pattern.compile("\\d+,\\d{1,2}");
    private static final int MAX_INTEGER_DIGITS = 16;

    private Amounts() {
    }

    public static Optional<BigDecimal> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String s = raw.trim();
        boolean negative = s.startsWith("-") || s.endsWith("-") || (s.startsWith("(") && s.endsWith(")"));
        String digits = s.replaceAll("[^0-9.,]", "");
        if (DECIMAL_COMMA.matcher(digits).matches()) {
            digits = digits.replace(',', '.');
        } else {
            digits = digits.replace(",", "");
        }
        if (!NUMBER.matcher(digits).matches()) {
            return Optional.empty();
        }
        String integerPart = digits.contains(".") ? digits.substring(0, digits.indexOf('.')) : digits;
        if (integerPart.replaceFirst("^0+(?=\\d)", "").length() > MAX_INTEGER_DIGITS) {
            return Optional.empty();
        }
        BigDecimal value = new BigDecimal(digits);
        return Optional.of(negative ? value.negate() : value);
    }
}
