package com.nibbank.monitor.persistence;

import com.nibbank.monitor.entity.TransactionTrace;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Transactions search box. Two index-friendly modes, never a substring scan over customer data:
 * <ul>
 *   <li><b>REFERENCE</b> — transaction-ID prefix (FT / TX references, case-insensitive like the column
 *       collation), or an exact IPS message id or sender/receiver bank code;</li>
 *   <li><b>CUSTOMER</b> — a complete account or phone number (any common phone spelling), matched exactly against
 *       the source account, destination account and phone. Partial numbers and names are not searchable, so the
 *       box cannot be used to probe customer data; customer look-ups are audited by the caller.</li>
 * </ul>
 */
public final class TransactionSearch {

    public enum Mode { REFERENCE, CUSTOMER }

    public record Plan(Mode mode, String term, List<String> customerValues) {
        public boolean touchesCustomerData() {
            return mode == Mode.CUSTOMER;
        }
    }

    private static final Pattern CUSTOMER_NUMBER = Pattern.compile("\\+?\\d{9,16}");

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
        return (root, query, cb) -> switch (plan.mode()) {
            case CUSTOMER -> cb.or(
                root.get("sourceAccount").in(plan.customerValues()),
                root.get("destinationAccount").in(plan.customerValues()),
                root.get("phoneNumber").in(plan.customerValues()));
            case REFERENCE -> cb.or(
                cb.like(root.get("transactionId"), LogSearch.escapeLike(plan.term()) + "%", '\\'),
                cb.equal(root.get("ipsMessageId"), plan.term()),
                cb.equal(root.get("senderBank"), plan.term()),
                cb.equal(root.get("receiverBank"), plan.term()));
        };
    }
}
