package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.util.Amounts;
import com.nibbank.monitor.util.LogTimestamps;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * SuperApp channel logs, two pipe-delimited layouts:
 * <ul>
 *   <li><b>NLog</b>: {@code time | eventId | LEVEL | logger | message} (the real SuperApp layout; payloads such as
 *       pretty-printed JSON or SQL continue on the following lines);</li>
 *   <li><b>NiB</b>: {@code time | LEVEL | server | service [| txId | phone | account | amount | message [| exception]]}.</li>
 * </ul>
 * The server column is ignored: the file's node is authoritative. Anything else is skipped, never guessed.
 */
@Component
public class PipeDelimitedParser implements LogParser {

    public static final String FORMAT = "PIPE_DELIMITED";
    private static final Pattern PIPE_SPLIT = Pattern.compile("\\s*\\|\\s*");

    @Override
    public String format() {
        return FORMAT;
    }

    @Override
    public ParseOutcome parse(LogRecord record, NodeContext node) {
        String[] t = PIPE_SPLIT.split(record.firstLine().strip());
        if (t.length < 4) {
            return ParseOutcome.skipped(ParseOutcome.UNRECOGNISED_FORMAT);
        }
        Optional<LocalDateTime> ts = LogTimestamps.parse(t[0], node.zone(), node.appZone());
        if (ts.isEmpty()) {
            return ParseOutcome.skipped(ParseOutcome.UNPARSEABLE_TIMESTAMP);
        }
        ParsedLogResult r = new ParsedLogResult();
        r.setTimestamp(ts.get());
        r.setRawLog(record.text());
        String header;

        LogLevel nlogLevel = t.length >= 5 && isDigits(t[1]) ? LogParser.levelOf(t[2]) : null;
        LogLevel nibLevel = LogParser.levelOf(t[1]);
        if (nlogLevel != null) {
            r.setLogLevel(nlogLevel);
            r.setRawLevel(ParserSupport.upper(t[2]));
            r.setServiceName(ParserSupport.clean(t[3]));
            header = join(t, 4);
        } else if (nibLevel != null) {
            r.setLogLevel(nibLevel);
            r.setRawLevel(ParserSupport.upper(t[1]));
            r.setServiceName(ParserSupport.clean(t[3]));
            if (t.length >= 9) {
                r.setTransactionId(ParserSupport.clean(t[4]));
                r.setPhoneNumber(ParserSupport.clean(t[5]));
                r.setAccountNumber(ParserSupport.clean(t[6]));
                String amount = ParserSupport.clean(t[7]);
                if (amount != null) {
                    Amounts.parse(amount).ifPresent(r::setAmount);
                }
                header = t[8];
                if (t.length >= 10) {
                    r.setExceptionDetails(ParserSupport.clean(join(t, 9)));
                }
            } else {
                header = join(t, 4);
            }
        } else {
            return ParseOutcome.skipped(ParseOutcome.UNRECOGNISED_FORMAT);
        }
        ParserSupport.applyBody(r, header, record.continuation(), false, false);
        return ParseOutcome.parsed(r);
    }

    private static boolean isDigits(String s) {
        return s != null && !s.isEmpty() && s.chars().allMatch(Character::isDigit);
    }

    private static String join(String[] tokens, int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < tokens.length; i++) {
            if (i > from) {
                sb.append(" | ");
            }
            sb.append(tokens[i]);
        }
        return sb.toString();
    }
}
