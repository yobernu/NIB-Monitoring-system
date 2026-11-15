package com.nibbank.monitor.support;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * H2 stand-in for MySQL {@code MATCH(message, service_name) AGAINST(? IN BOOLEAN MODE)} (registered
 * as FTS_MATCH by the H2 test migrations). It implements the subset of boolean mode that
 * {@code LogSearch} generates: every {@code +term*} must be a prefix of some word in either column,
 * compared case-insensitively. Words are runs of letters, digits and underscores, like InnoDB's parser.
 */
public final class H2FullText {

    private static final Pattern WORD_SPLIT = Pattern.compile("[^\\p{L}\\p{N}_]+");

    private H2FullText() {
    }

    public static Double match(String message, String serviceName, String booleanQuery) {
        if (booleanQuery == null || booleanQuery.isBlank()) {
            return 0d;
        }
        String[] words = WORD_SPLIT.split(((message == null ? "" : message) + " " + (serviceName == null ? "" : serviceName))
            .toLowerCase(Locale.ROOT));
        for (String term : booleanQuery.trim().split("\\s+")) {
            String t = term.toLowerCase(Locale.ROOT);
            if (t.startsWith("+")) {
                t = t.substring(1);
            }
            boolean prefix = t.endsWith("*");
            if (prefix) {
                t = t.substring(0, t.length() - 1);
            }
            if (t.isEmpty()) {
                continue;
            }
            boolean found = false;
            for (String w : words) {
                if (prefix ? w.startsWith(t) : w.equals(t)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return 0d;
            }
        }
        return 1d;
    }
}
