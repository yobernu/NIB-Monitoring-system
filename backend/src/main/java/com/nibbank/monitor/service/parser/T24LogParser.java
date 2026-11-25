package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.util.LogTimestamps;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * T24 core banking structured text (format {@code STRUCTURED_TEXT}; {@code STANDARD} is its historical alias):
 * <pre>time [LEVEL]? [thread]? host? Component(: | - )message</pre>
 * The level may be bracketed or bare and in any case (WARNING, SEVERE, FATAL…); without one the entry is INFO.
 * A host token is accepted only when it is the node's own name or IP, or looks like a host name (contains a digit,
 * dot or dash); it is never used for attribution. A line without a component is skipped, not guessed.
 * <p>
 * Go-live gate (see GO_LIVE_RUNBOOK): no real T24 sample exists yet, so this grammar must be signed off on an
 * anonymised production sample before T24 files are routed to it.
 */
@Component
public class T24LogParser implements LogParser {

    public static final String FORMAT = "STRUCTURED_TEXT";

    private static final Pattern COMPONENT = Pattern.compile("^([A-Za-z_][A-Za-z0-9_.$/-]{0,99})(?::\\s*|\\s+-\\s+)(.*)$");
    private static final Pattern HOST_LIKE = Pattern.compile("^(?=\\S*[\\d.-])[A-Za-z0-9.-]{2,63}$");

    @Override
    public String format() {
        return FORMAT;
    }

    @Override
    public ParseOutcome parse(LogRecord record, NodeContext node) {
        String first = record.firstLine().strip();
        Matcher lead = LogTimestamps.LEADING.matcher(first);
        if (!lead.lookingAt()) {
            return ParseOutcome.skipped(ParseOutcome.UNRECOGNISED_FORMAT);
        }
        Optional<LocalDateTime> ts = LogTimestamps.parse(lead.group(1), node.zone(), node.appZone());
        if (ts.isEmpty()) {
            return ParseOutcome.skipped(ParseOutcome.UNPARSEABLE_TIMESTAMP);
        }
        String rest = first.substring(lead.end()).strip();

        String rawLevel = null;
        if (rest.startsWith("[")) {
            int close = rest.indexOf(']');
            if (close > 1 && LogParser.levelOf(rest.substring(1, close)) != null) {
                rawLevel = rest.substring(1, close).trim();
                rest = rest.substring(close + 1).strip();
            }
        }
        if (rawLevel == null) {
            String word = ParserSupport.firstWord(rest);
            if (word != null && LogParser.levelOf(word) != null) {
                rawLevel = word;
                rest = rest.substring(word.length()).strip();
            }
        }
        if (rest.startsWith("[")) { // thread
            int close = rest.indexOf(']');
            if (close > 0 && close <= 120) {
                rest = rest.substring(close + 1).strip();
            }
        }

        Matcher component = COMPONENT.matcher(rest);
        if (!component.matches()) {
            String host = ParserSupport.firstWord(rest);
            if (host == null || !(isNode(host, node) || HOST_LIKE.matcher(host).matches())) {
                return ParseOutcome.skipped(ParseOutcome.UNRECOGNISED_FORMAT);
            }
            component = COMPONENT.matcher(rest.substring(host.length()).strip());
            if (!component.matches()) {
                return ParseOutcome.skipped(ParseOutcome.UNRECOGNISED_FORMAT);
            }
        }

        LogLevel level = rawLevel == null ? LogLevel.INFO : LogParser.levelOf(rawLevel);
        ParsedLogResult r = new ParsedLogResult();
        r.setTimestamp(ts.get());
        r.setLogLevel(level);
        r.setRawLevel(ParserSupport.upper(rawLevel));
        r.setServiceName(component.group(1));
        r.setRawLog(record.text());
        ParserSupport.applyBody(r, component.group(2), record.continuation(), false, false);
        return ParseOutcome.parsed(r);
    }

    private static boolean isNode(String token, NodeContext node) {
        return token.equalsIgnoreCase(node.name()) || (node.ipAddress() != null && token.equals(node.ipAddress()));
    }
}
