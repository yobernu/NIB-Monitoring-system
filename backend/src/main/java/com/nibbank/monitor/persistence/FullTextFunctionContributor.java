package com.nibbank.monitor.persistence;

import org.hibernate.boot.model.FunctionContributions;
import org.hibernate.boot.model.FunctionContributor;
import org.hibernate.dialect.MySQLDialect;
import org.hibernate.type.StandardBasicTypes;

/**
 * Registers {@code fts_match(message, serviceName, booleanQuery)} for JPA criteria queries.
 * <ul>
 *   <li>MySQL renders {@code MATCH(message, service_name) AGAINST(? IN BOOLEAN MODE)}, served by the
 *       FULLTEXT index {@code ft_logs_message_service} (migration V2). The query text is always a bind
 *       parameter built by {@code LogSearch}.</li>
 *   <li>Other databases (H2 in tests) call a function of the same name created by their migrations.</li>
 * </ul>
 * Loaded through META-INF/services/org.hibernate.boot.model.FunctionContributor.
 */
public class FullTextFunctionContributor implements FunctionContributor {

    // Nothing calls fts_match at the moment: the Logs search matches substrings with LIKE so that a term can be
    // found in the middle or at the end of a word, which MATCH ... AGAINST cannot do. The registration and the
    // ft_logs_message_service index are kept because they are the way back if substring scans prove too slow on a
    // full-size logs table (see docs/OPERATIONS.md §9).

    public static final String FUNCTION = "fts_match";

    @Override
    public void contributeFunctions(FunctionContributions contributions) {
        String pattern = contributions.getDialect() instanceof MySQLDialect
            ? "match(?1, ?2) against(?3 in boolean mode)"
            : "fts_match(?1, ?2, ?3)";
        contributions.getFunctionRegistry().registerPattern(FUNCTION, pattern,
            contributions.getTypeConfiguration().getBasicTypeRegistry().resolve(StandardBasicTypes.DOUBLE));
    }
}
