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
 * Turns the Logs search box into case-insensitive search predicates supporting prefix, infix, and suffix matching:
 * <ul>
 *   <li><b>TEXT</b>: whitespace-separated tokens are matched as substrings ({@code LIKE '%token%'}) across
 *       the message, service name and server name; every token must match, in any order. Also computes a boolean
 *       full-text query string for callers such as the assistant. {@code FULL_TEXT} and {@code SUBSTRING} name the
 *       same search; they differ only in whether that query string could be derived.</li>
 *   <li><b>TRANSACTION</b>: transaction-ID or IPS message-ID substring ({@code LIKE '%x%'}: prefix, middle or suffix).</li>
 *   <li><b>CUSTOMER</b>: customer account, creditor account, or phone number substring ({@code LIKE '%x%'}),
 *       with Ethiopian mobile spelling normalisation (both full and partial local/international prefixes).</li>
 *   <li><b>AUTO</b> (default): a single token containing a digit (or a formatted phone/account number) is matched
 *       against transaction ID, IPS message ID, customer accounts, phone number, message, service name and server
 *       name; anything else is TEXT.</li>
 * </ul>
 * Comparisons are explicitly lowercased so behaviour is identical on MySQL and H2.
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

    /** What will be searched; {@code customerValues} are account/phone candidates. */
    public record Plan(Mode mode, String term, String booleanQuery, List<String> customerValues) {

        /**
         * True when the search could reach a customer identifier, so the caller must record a PII look-up.
         * <p>
         * That is not only the modes that query the account and phone columns. Since text search matches any part
         * of the message, and messages carry account numbers, a digit fragment typed into the message box finds
         * customers just as surely as the customer box does — {@code 3555} matches {@code 700099883555}. Any run of
         * four or more digits therefore counts, whatever the scope. Recording a few searches that turned out to be
         * error codes is the cheaper mistake.
         */
        public boolean touchesCustomerData() {
            return mode == Mode.CUSTOMER
                || (mode == Mode.IDENTIFIER && term.replaceAll("\\D", "").length() >= 9)
                || DIGIT_RUN.matcher(term).find();
        }
    }

    /** Minimum word length for boolean full-text token extraction (used by ChatbotService). */
    static final int MIN_WORD_LENGTH = 3;
    static final int MAX_WORDS = 8;
    private static final Pattern WORD_SPLIT = Pattern.compile("[^\\p{L}\\p{N}_]+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s");
    /** Four digits in a row: short enough to be the tail of an account number a search could be probing for. */
    private static final Pattern DIGIT_RUN = Pattern.compile("\\d{4}");
    private static final Pattern WHITESPACE_SPLIT = Pattern.compile("\\s+");
    private static final Pattern PHONE_OR_ACCOUNT_CHARS = Pattern.compile("[\\d\\s()+\\-.]+");
    private static final Pattern ET_MOBILE_LOCAL = Pattern.compile("0([79]\\d{8})");
    private static final Pattern ET_MOBILE_INTL = Pattern.compile("\\+?251([79]\\d{8})");
    private static final Pattern ET_MOBILE_LOCAL_PREFIX = Pattern.compile("0([79]\\d+)");
    private static final Pattern ET_MOBILE_INTL_PREFIX = Pattern.compile("\\+?251([79]\\d+)");

    private LogSearch() {
    }

    public static Plan plan(String rawTerm, Scope scope) {
        String term = rawTerm.trim();
        return switch (scope == null ? Scope.AUTO : scope) {
            case TRANSACTION -> new Plan(Mode.TRANSACTION, term, null, List.of());
            case CUSTOMER -> new Plan(Mode.CUSTOMER, term, null, customerVariants(term));
            case TEXT -> text(term);
            case AUTO -> isAutoIdentifier(term)
                ? new Plan(Mode.IDENTIFIER, term, null, customerVariants(term))
                : text(term);
        };
    }

    private static boolean isAutoIdentifier(String term) {
        if (!term.chars().anyMatch(Character::isDigit)) {
            return false;
        }
        return !WHITESPACE.matcher(term).find() || PHONE_OR_ACCOUNT_CHARS.matcher(term).matches();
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

    /** The term itself plus equivalent local/international Ethiopian mobile spellings (full or prefix). */
    public static List<String> customerVariants(String term) {
        Set<String> values = new LinkedHashSet<>();
        values.add(term);
        String compact = term.replaceAll("[\\s()\\-.]", "");
        if (!compact.isEmpty()) {
            values.add(compact);
        }
        var local = ET_MOBILE_LOCAL.matcher(compact);
        var intl = ET_MOBILE_INTL.matcher(compact);
        String subscriber = local.matches() ? local.group(1) : intl.matches() ? intl.group(1) : null;
        if (subscriber != null) {
            values.add("+251" + subscriber);
            values.add("251" + subscriber);
            values.add("0" + subscriber);
            return new ArrayList<>(values);
        }
        var localPrefix = ET_MOBILE_LOCAL_PREFIX.matcher(compact);
        if (localPrefix.matches()) {
            String sub = localPrefix.group(1);
            values.add("+251" + sub);
            values.add("251" + sub);
            return new ArrayList<>(values);
        }
        var intlPrefix = ET_MOBILE_INTL_PREFIX.matcher(compact);
        if (intlPrefix.matches()) {
            String sub = intlPrefix.group(1);
            values.add("+251" + sub);
            values.add("251" + sub);
            values.add("0" + sub);
        }
        return new ArrayList<>(values);
    }

    public static Specification<LogEntry> toSpecification(Plan plan) {
        return (root, query, cb) -> {
            String lowerTerm = plan.term().toLowerCase(Locale.ROOT);
            String anyPattern = "%" + escapeLike(lowerTerm) + "%";
            return switch (plan.mode()) {
                // Both text modes behave the same way: every word must appear somewhere, in any order. They differ
                // only in whether a boolean full-text query was derived for the assistant.
                case FULL_TEXT, SUBSTRING -> textPredicate(root, cb, lowerTerm, anyPattern);
                case TRANSACTION -> cb.or(
                    cb.like(cb.lower(root.get("transactionId")), anyPattern, '\\'),
                    cb.like(cb.lower(root.get("ipsMessageId")), anyPattern, '\\'));
                case CUSTOMER -> customerLikePredicate(root, cb, plan.customerValues());
                case IDENTIFIER -> {
                    List<Predicate> any = new ArrayList<>();
                    any.add(cb.like(cb.lower(root.get("transactionId")), anyPattern, '\\'));
                    any.add(cb.like(cb.lower(root.get("ipsMessageId")), anyPattern, '\\'));
                    any.add(customerLikePredicate(root, cb, plan.customerValues()));
                    any.add(textPredicate(root, cb, lowerTerm, anyPattern));
                    yield cb.or(any.toArray(Predicate[]::new));
                }
            };
        };
    }

    /** Every whitespace-separated word must match part of the message, the service name or the server name. */
    private static Predicate textPredicate(jakarta.persistence.criteria.Root<LogEntry> root,
                                           jakarta.persistence.criteria.CriteriaBuilder cb,
                                           String lowerTerm, String anyPattern) {
        List<Predicate> perToken = new ArrayList<>();
        for (String token : splitSearchTokens(lowerTerm)) {
            String p = "%" + escapeLike(token) + "%";
            perToken.add(anyTextColumn(root, cb, p));
        }
        return perToken.isEmpty() ? anyTextColumn(root, cb, anyPattern) : cb.and(perToken.toArray(Predicate[]::new));
    }

    private static Predicate anyTextColumn(jakarta.persistence.criteria.Root<LogEntry> root,
                                           jakarta.persistence.criteria.CriteriaBuilder cb, String pattern) {
        return cb.or(
            cb.like(cb.lower(root.get("message")), pattern, '\\'),
            cb.like(cb.lower(root.get("serviceName")), pattern, '\\'),
            cb.like(cb.lower(root.get("serverName")), pattern, '\\'));
    }

    private static Predicate customerLikePredicate(jakarta.persistence.criteria.Root<LogEntry> root,
                                                   jakarta.persistence.criteria.CriteriaBuilder cb,
                                                   List<String> candidates) {
        List<Predicate> any = new ArrayList<>();
        for (String candidate : candidates) {
            if (candidate == null || candidate.isEmpty()) {
                continue;
            }
            String p = "%" + escapeLike(candidate.toLowerCase(Locale.ROOT)) + "%";
            any.add(cb.like(cb.lower(root.get("accountNumber")), p, '\\'));
            any.add(cb.like(cb.lower(root.get("creditorAccount")), p, '\\'));
            any.add(cb.like(cb.lower(root.get("phoneNumber")), p, '\\'));
        }
        return any.isEmpty() ? cb.disjunction() : cb.or(any.toArray(Predicate[]::new));
    }

    private static List<String> splitSearchTokens(String lowerTerm) {
        List<String> tokens = new ArrayList<>();
        for (String raw : WHITESPACE_SPLIT.split(lowerTerm)) {
            if (!raw.isEmpty() && tokens.size() < MAX_WORDS) {
                tokens.add(raw);
            }
        }
        return tokens;
    }

    public static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
