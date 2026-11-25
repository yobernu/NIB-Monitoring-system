package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.util.LogTimestamps;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * WSO2 ESB and EthSwitch gateway logs, two bracketed layouts:
 * <ul>
 *   <li><b>WSO2 Carbon</b>: {@code [yyyy-MM-dd HH:mm:ss,SSS]  LEVEL {logger} - message} — ISO 20022 envelopes and
 *       JSON payloads (often HTML-escaped) continue on the following lines;</li>
 *   <li><b>NiB</b>: {@code [time] [LEVEL] [server] [service] body} — the body is usually flat XML.</li>
 * </ul>
 * Business fields come from the whole entry ({@link PayloadFieldExtractor}); the server column is ignored.
 */
@Component
public class XmlBracketedParser implements LogParser {

    public static final String FORMAT = "XML_BRACKETED";

    private static final Pattern NIB = Pattern.compile(
        "^\\[([^\\]]{10,40})\\]\\s*\\[([^\\]]{1,20})\\]\\s*\\[([^\\]]{0,100})\\]\\s*\\[([^\\]]{0,100})\\]\\s?(.*)$");
    private static final Pattern CARBON = Pattern.compile(
        "^\\[([^\\]]{10,40})\\]\\s+([A-Za-z]{3,8})\\s+\\{([^}]{1,200})\\}\\s*(?:-\\s?)?(.*)$");

    @Override
    public String format() {
        return FORMAT;
    }

    @Override
    public ParseOutcome parse(LogRecord record, NodeContext node) {
        String first = record.firstLine().strip();
        String tsToken;
        String rawLevel;
        String service;
        String header;
        Matcher nib = NIB.matcher(first);
        Matcher carbon = CARBON.matcher(first);
        if (nib.matches()) {
            tsToken = nib.group(1);
            rawLevel = nib.group(2);
            service = nib.group(4);
            header = nib.group(5);
        } else if (carbon.matches()) {
            tsToken = carbon.group(1);
            rawLevel = carbon.group(2);
            service = carbon.group(3);
            header = carbon.group(4);
        } else {
            return ParseOutcome.skipped(ParseOutcome.UNRECOGNISED_FORMAT);
        }
        LogLevel level = LogParser.levelOf(rawLevel);
        if (level == null) {
            return ParseOutcome.skipped(ParseOutcome.UNRECOGNISED_FORMAT);
        }
        Optional<LocalDateTime> ts = LogTimestamps.parse(tsToken, node.zone(), node.appZone());
        if (ts.isEmpty()) {
            return ParseOutcome.skipped(ParseOutcome.UNPARSEABLE_TIMESTAMP);
        }
        ParsedLogResult r = new ParsedLogResult();
        r.setTimestamp(ts.get());
        r.setLogLevel(level);
        r.setRawLevel(ParserSupport.upper(rawLevel));
        r.setServiceName(ParserSupport.clean(service));
        r.setRawLog(record.text());
        ParserSupport.applyBody(r, header, record.continuation(), true, true);
        return ParseOutcome.parsed(r);
    }
}
