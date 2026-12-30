package com.nibbank.monitor.persistence;

import com.nibbank.monitor.entity.TransactionTrace;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Transactions search box, matching the Logs search box so that a reference found on one page is found on the
 * other:
 * <ul>
 *   <li><b>REFERENCE</b> — any part of the transaction ID or the IPS message id (prefix, middle or suffix), or an
 *       exact sender/receiver bank code;</li>
 *   <li><b>CUSTOMER</b> — any part of an account or phone number (with the common Ethiopian mobile spellings),
 *       matched against the source account, destination account and phone. Names are not searchable.</li>
 * </ul>
 * A partial number reaches customer data, so {@link Plan#touchesCustomerData()} is true for anything that could be
 * a fragment of one, and the caller records the look-up.
 */
public final class TransactionSearch {

    public enum Mode { REFERENCE, CUSTOMER }

    public record Plan(Mode mode, String term, List<String> customerValues) {
        public boolean touchesCustomerData() {
            return mode == Mode.CUSTOMER || DIGIT_RUN.matcher(term).find();
        }
    }

    private static final Pattern CUSTOMER_NUMBER = Pattern.compile("\\+?\\d{4,16}");
    /** Four digits in a row: short enough to be the tail of an account number a search could be probing for. */
    private static final Pattern DIGIT_RUN = Pattern.compile("\\d{4}");

    private TransactionSearch() {
    }

    public static Plan plan(String rawTerm) {
        String term = rawTerm.trim();
        String compact = term.replaceAll("[\\s()\\-.]", "");
        if (CUSTOMER_NUMBER.matcher(compact).matches()) {
            return new Plan(Mode.CUSTOMER, compact, LogSearch.customerVariants(compact));
        }
        return new Plan(Mode.REFERENCE, term, List.of());
    }

    public static Specification<TransactionTrace> toSpecification(Plan plan) {
        return (root, query, cb) -> {
            String pattern = "%" + LogSearch.escapeLike(plan.term().toLowerCase(java.util.Locale.ROOT)) + "%";
            return switch (plan.mode()) {
                case CUSTOMER -> {
                    List<jakarta.persistence.criteria.Predicate> any = new java.util.ArrayList<>();
                    for (String candidate : plan.customerValues()) {
                        if (candidate == null || candidate.isEmpty()) {
                            continue;
                        }
                        String p = "%" + LogSearch.escapeLike(candidate.toLowerCase(java.util.Locale.ROOT)) + "%";
                        any.add(cb.like(cb.lower(root.get("sourceAccount")), p, '\\'));
                        any.add(cb.like(cb.lower(root.get("destinationAccount")), p, '\\'));
                        any.add(cb.like(cb.lower(root.get("phoneNumber")), p, '\\'));
                    }
                    yield any.isEmpty() ? cb.disjunction()
                        : cb.or(any.toArray(jakarta.persistence.criteria.Predicate[]::new));
                }
                case REFERENCE -> cb.or(
                    cb.like(cb.lower(root.get("transactionId")), pattern, '\\'),
                    cb.like(cb.lower(root.get("ipsMessageId")), pattern, '\\'),
                    cb.equal(root.get("senderBank"), plan.term()),
                    cb.equal(root.get("receiverBank"), plan.term()));
            };
        };
    }
}
