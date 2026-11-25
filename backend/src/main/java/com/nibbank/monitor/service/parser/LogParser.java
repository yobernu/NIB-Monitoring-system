package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.util.LogTimestamps;

import java.util.Locale;

/**
 * Parser for one node log format. Every supported format starts an entry with a time stamp at the beginning of
 * the line (optionally in '['); any other line continues the current entry.
 */
public interface LogParser {

    /** PIPE_DELIMITED, XML_BRACKETED or STRUCTURED_TEXT. */
    String format();

    ParseOutcome parse(LogRecord record, NodeContext node);

    default boolean isEntryStart(String line) {
        return line != null && LogTimestamps.LEADING.matcher(line).lookingAt();
    }

    /** Maps a source level to the stored level; null when the word is not a level. */
    static LogLevel levelOf(String raw) {
        if (raw == null) {
            return null;
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "TRACE", "DEBUG", "VERBOSE", "FINE", "FINER", "FINEST", "INFO", "INFORMATION", "NOTICE" -> LogLevel.INFO;
            case "WARN", "WARNING" -> LogLevel.WARN;
            case "ERROR", "ERR", "SEVERE" -> LogLevel.ERROR;
            case "CRITICAL", "CRIT", "FATAL", "EMERG", "ALERT" -> LogLevel.CRITICAL;
            default -> null;
        };
    }
}
