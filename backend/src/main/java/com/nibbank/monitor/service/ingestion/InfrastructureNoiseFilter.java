package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.service.parser.ParsedLogResult;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * FR-1.4 — infrastructure noise suppression, decided per parsed entry on (level, logger, first message line):
 * <ul>
 *   <li><b>never</b> drops WARN, ERROR or CRITICAL — a failing database call or HTTP client is a real event;</li>
 *   <li>drops framework chatter by logger (EF Core, ASP.NET Core, Microsoft.Extensions, System.Net.Http,
 *       LinqToDB) and ORM / SQL statements by content (matched structurally, so a business message that merely
 *       says "update" or "select" is kept);</li>
 *   <li>drops entries below the node's optional minimum level ({@code INFO}: no TRACE/DEBUG; {@code WARN}: only
 *       warnings and worse).</li>
 * </ul>
 * Stack frames and payload lines are part of their entry (see {@link LogEntryAssembler}), so they are never judged
 * on their own.
 */
public final class InfrastructureNoiseFilter {

    public enum Verdict { KEEP, NOISE, BELOW_MIN_LEVEL }

    private static final List<String> NOISY_LOGGERS = List.of(
        "microsoft.entityframeworkcore", "microsoft.aspnetcore", "microsoft.extensions", "system.net.http",
        "oracle.entityframeworkcore", "linqtodb");

    /**
     * Structural SQL (upper-cased input): SELECT followed by a column-list token, INSERT INTO table (cols|VALUES|SELECT),
     * UPDATE table SET, DELETE FROM table.
     */
    static final Pattern SQL_STATEMENT = Pattern.compile(
        "\\bSELECT\\s*(?:TOP\\s*\\(?\\d+\\)?\\s*|DISTINCT\\s+)?(?:[\"\\[*`]|[A-Z_][A-Z0-9_]*\\.[A-Z_\"\\[`*]|(?:COUNT|SUM|MAX|MIN|AVG|CAST|COALESCE)\\s*\\()"
            + "|\\bINSERT\\s+INTO\\s+[\"\\[`]?[A-Z0-9_.]+[\"\\]`]?\\s*(?:\\(|VALUES\\b|SELECT\\b)"
            + "|\\bUPDATE\\s+[\"\\[`]?[A-Z0-9_.]+[\"\\]`]?(?:\\s+AS\\s+[\"\\[`]?\\w+[\"\\]`]?)?\\s+SET\\b"
            + "|\\bDELETE\\s+FROM\\s+[\"\\[`]?[A-Z0-9_.]+[\"\\]`]?(?:\\s+WHERE\\b|\\s*;|\\s*$)");

    /** ORM / data-access / expression-tree chatter (upper-cased first message line). */
    private static final List<String> NOISY_MARKERS = List.of(
        "EXECUTED DBCOMMAND", "EXECUTING DBCOMMAND", "OPENING CONNECTION", "OPENED CONNECTION", "CLOSING CONNECTION",
        "CLOSED CONNECTION", "CONNECTION OPENED", "CONNECTION CLOSED", "COMPILING QUERY", "LIFTABLE CONSTANT:",
        "PARENTIDENTIFIERVALUECOMPARERS", "QUERYCOMPILATIONCONTEXT", "SHAPEDQUERYCOMPILINGEXPRESSIONVISITOR",
        "RELATIONALQUERYABLEMETHODTRANSLATINGEXPRESSIONVISITOR", "K__BACKINGFIELD", "LAMBDAEXPRESSION",
        "ORACLERELATIONALCOMMAND", "ORACLEEXECUTIONSTRATEGY", "WHERE(T =>", "WHERE(X =>", "WHERE(A =>", "WHERE(U =>");

    /** Messages that are an SQL clause on their own (the head of a statement continued on the next lines). */
    private static final Pattern SQL_CLAUSE_START = Pattern.compile(
        "^(?:FROM\\s*[\"(\\[]|WHERE\\s*[\"(\\[]|(?:LEFT|INNER|RIGHT|CROSS)\\s+JOIN\\b|ORDER BY\\b|GROUP BY\\b|DECLARE\\b|BEGIN\\s*$|END;)");

    private InfrastructureNoiseFilter() {
    }

    public static Verdict classify(ParsedLogResult entry, String nodeMinLevel) {
        LogLevel level = entry.getLogLevel();
        if (level == LogLevel.WARN || level == LogLevel.ERROR || level == LogLevel.CRITICAL) {
            return Verdict.KEEP;
        }
        if (belowMinimum(entry.getRawLevel(), nodeMinLevel)) {
            return Verdict.BELOW_MIN_LEVEL;
        }
        return isNoise(level, entry.getServiceName(), entry.getMessage()) ? Verdict.NOISE : Verdict.KEEP;
    }

    /** True for framework / ORM chatter; always false for WARN and above. */
    public static boolean isNoise(LogLevel level, String logger, String message) {
        if (level == LogLevel.WARN || level == LogLevel.ERROR || level == LogLevel.CRITICAL) {
            return false;
        }
        if (logger != null) {
            String l = logger.toLowerCase(Locale.ROOT);
            for (String prefix : NOISY_LOGGERS) {
                if (l.startsWith(prefix)) {
                    return true;
                }
            }
        }
        if (message == null || message.isBlank()) {
            return false;
        }
        int nl = message.indexOf('\n');
        String first = (nl < 0 ? message : message.substring(0, nl)).strip().toUpperCase(Locale.ROOT);
        for (String marker : NOISY_MARKERS) {
            if (first.contains(marker)) {
                return true;
            }
        }
        return SQL_STATEMENT.matcher(first).find() || SQL_CLAUSE_START.matcher(first).find();
    }

    /** Rank of a source level: 0 TRACE, 1 DEBUG, 2 INFO, 3 WARN, 4 ERROR+; a missing level counts as INFO. */
    static int rank(String rawLevel) {
        if (rawLevel == null) {
            return 2;
        }
        return switch (rawLevel.trim().toUpperCase(Locale.ROOT)) {
            case "TRACE", "VERBOSE", "FINEST", "FINER" -> 0;
            case "DEBUG", "FINE" -> 1;
            case "WARN", "WARNING" -> 3;
            case "ERROR", "ERR", "SEVERE", "CRITICAL", "CRIT", "FATAL", "EMERG", "ALERT" -> 4;
            default -> 2;
        };
    }

    static boolean belowMinimum(String rawLevel, String nodeMinLevel) {
        if (nodeMinLevel == null || nodeMinLevel.isBlank()) {
            return false;
        }
        return rank(rawLevel) < rank(nodeMinLevel);
    }
}
