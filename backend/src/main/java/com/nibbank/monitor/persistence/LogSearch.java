package com.nibbank.monitor.persistence;

import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.exception.ApiException;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns the Logs search box into an index-friendly predicate (Phase 3: no more {@code LIKE '%x%'} scans
 * over every column).
 * <ul>
 *   <li><b>TEXT</b>: words of 3+ characters become a full-text boolean query {@code +word*} over the
 *       message and service name (MySQL FULLTEXT index). Input without such a word (e.g. "ab" or "%")
 *       falls back to an escaped substring match.</li>
 *   <li><b>TRANSACTION</b>: transaction-ID prefix ({@code LIKE 'x%'} uses the transaction index).</li>
 *   <li><b>CUSTOMER</b>: exact account number or phone (common phone spellings are normalised).</li>
 *   <li><b>AUTO</b> (default): a single token containing a digit is treated as an identifier
 *       (transaction prefix or exact account/phone); anything else is TEXT.</li>
 * </ul>
 * Comparisons follow the column collation (case-insensitive on MySQL utf8mb4_0900_ai_ci).
 */
public final class LogSearch {

    public enum Scope {
        AUTO, TEXT, TRANSACTION, CUSTOMER;

        public static Scope parse(String value) {
            if (value == null || value.isBlank()) {
                return AUTO;
            }
            try {
                return Scope.valueOf(value.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("Parameter 'searchIn' must be one of: AUTO, TEXT, TRANSACTION, CUSTOMER");
            }
        }
    }

    public enum Mode { FULL_TEXT, SUBSTRING, IDENTIFIER, TRANSACTION, CUSTOMER }

    /** What will be searched; {@code customerValues} are exact account/phone candidates. */
    public record Plan(Mode mode, String term, String booleanQuery, List<String> customerValues) {

        /** True when the search compares customer identifiers (looked up against PII columns). */
        public boolean touchesCustomerData() {
            return mode == Mode.CUSTOMER || (mode == Mode.IDENTIFIER && term.replaceAll("\\D", "").length() >= 9);
        }
    }

    /** InnoDB indexes words of at least innodb_ft_min_token_size (default 3) characters. */
    static final int MIN_WORD_LENGTH = 3;
    static final int MAX_WORDS = 8;
    private static final Pattern WORD_SPLIT = Pattern.compile("[^\\p{L}\\p{N}_]+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s");
    private static final Pattern ET_MOBILE_LOCAL = Pattern.compile("0([79]\\d{8})");
    private static final Pattern ET_MOBILE_INTL = Pattern.compile("\\+?251([79]\\d{8})");

    private LogSearch() {
    }

    public static Plan plan(String rawTerm, Scope scope) {
        String term = rawTerm.trim();
        return switch (scope == null ? Scope.AUTO : scope) {
            case TRANSACTION -> new Plan(Mode.TRANSACTION, term, null, List.of());
            case CUSTOMER -> new Plan(Mode.CUSTOMER, term, null, customerVariants(term));
            case TEXT -> text(term);
            case AUTO -> !WHITESPACE.matcher(term).find() && term.chars().anyMatch(Character::isDigit)
                ? new Plan(Mode.IDENTIFIER, term, null, customerVariants(term))
                : text(term);
        };
    }

    private static Plan text(String term) {
        Set<String> words = new LinkedHashSet<>();
        for (String w : WORD_SPLIT.split(term.toLowerCase(Locale.ROOT))) {
            if (w.length() >= MIN_WORD_LENGTH && words.size() < MAX_WORDS) {
                words.add(w);
            }
        }
        if (words.isEmpty()) {
            return new Plan(Mode.SUBSTRING, term, null, List.of());
        }
        StringBuilder q = new StringBuilder();
        for (String w : words) {
            if (!q.isEmpty()) {
                q.append(' ');
            }
            q.append('+').append(w).append('*');
        }
        return new Plan(Mode.FULL_TEXT, term, q.toString(), List.of());
    }

    /** The term itself plus the other common spellings of an Ethiopian mobile number. */
    public static List<String> customerVariants(String term) {
        Set<String> values = new LinkedHashSet<>();
        values.add(term);
        String compact = term.replaceAll("[\\s()\\-.]", "");
        values.add(compact);
        var local = ET_MOBILE_LOCAL.matcher(compact);
        var intl = ET_MOBILE_INTL.matcher(compact);
        String subscriber = local.matches() ? local.group(1) : intl.matches() ? intl.group(1) : null;
        if (subscriber != null) {
            values.add("+251" + subscriber);
            values.add("251" + subscriber);
            values.add("0" + subscriber);
        }
        return new ArrayList<>(values);
    }

    public static Specification<LogEntry> toSpecification(Plan plan) {
        return (root, query, cb) -> {
            String escaped = escapeLike(plan.term());
            return switch (plan.mode()) {
                case FULL_TEXT -> cb.greaterThan(
                    cb.function(FullTextFunctionContributor.FUNCTION, Double.class,
                        root.get("message"), root.get("serviceName"), cb.literal(plan.booleanQuery())),
                    0d);
                case SUBSTRING -> {
                    String pattern = "%" + escapeLike(plan.term().toLowerCase(Locale.ROOT)) + "%";
                    yield cb.or(
                        cb.like(cb.lower(root.get("message")), pattern, '\\'),
                        cb.like(cb.lower(root.get("serviceName")), pattern, '\\'));
                }
                case TRANSACTION -> cb.like(root.get("transactionId"), escaped + "%", '\\');
                case CUSTOMER -> cb.or(
                    root.get("accountNumber").in(plan.customerValues()),
                    root.get("phoneNumber").in(plan.customerValues()));
                case IDENTIFIER -> {
                    List<Predicate> any = new ArrayList<>();
                    any.add(cb.like(root.get("transactionId"), escaped + "%", '\\'));
                    any.add(root.get("accountNumber").in(plan.customerValues()));
                    any.add(root.get("phoneNumber").in(plan.customerValues()));
                    yield cb.or(any.toArray(Predicate[]::new));
                }
            };
        };
    }

    public static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
