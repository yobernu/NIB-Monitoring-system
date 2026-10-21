package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.entity.LogLevel;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class StandardLogParser implements LogParser {

    private static final Pattern STD_PATTERN = Pattern.compile(
        "^([0-9-:\\. ]{19,23})\\s*\\[?([A-Z]+)\\]?\\s*([a-zA-Z0-9_-]+)?\\s*([a-zA-Z0-9_.-]+)?:?\\s*(.*)$"
    );

    private static final Pattern TX_PATTERN = Pattern.compile("(TX-[A-Za-z0-9_-]+|TX[0-9]+)");
    private static final Pattern PHONE_PATTERN = Pattern.compile("(\\+?251[0-9]{9}|09[0-9]{8}|07[0-9]{8})");
    private static final Pattern ACC_PATTERN = Pattern.compile("(?:Account|Acc|A/C|acc):?\\s*([0-9]{10,16})", Pattern.CASE_INSENSITIVE);
    private static final Pattern AMT_PATTERN = Pattern.compile("(?:Amount|Amt|ETB|debited|credited):?\\s*([0-9]+\\.[0-9]{2})", Pattern.CASE_INSENSITIVE);

    @Override
    public boolean supports(String logLine, String serverFormat) {
        if (logLine == null || logLine.isBlank()) {
            return false;
        }
        if (com.nibbank.monitor.service.LogIngestionService.isInfrastructureNoise(logLine)) {
            return false;
        }
        // If the source server format is PIPE_DELIMITED, do not absorb fragmented lines
        if ("PIPE_DELIMITED".equalsIgnoreCase(serverFormat)) {
            return false;
        }
        return true;
    }

    @Override
    public ParsedLogResult parse(String logLine, String serverNameFallback) {
        if (logLine == null || logLine.isBlank()) {
            return null;
        }

        ParsedLogResult result = new ParsedLogResult();
        result.setRawLog(logLine);

        Matcher matcher = STD_PATTERN.matcher(logLine.trim());
        if (matcher.find()) {
            result.setTimestamp(parseTimestamp(matcher.group(1)));
            result.setLogLevel(parseLogLevel(matcher.group(2)));

            String srv = matcher.group(3);
            result.setServerName(srv != null && !srv.isBlank() ? srv.trim() : serverNameFallback);

            String svc = matcher.group(4);
            result.setServiceName(svc != null && !svc.isBlank() ? svc.trim() : "CoreEngine");

            String msg = matcher.group(5);
            result.setMessage(msg != null ? msg.trim() : "System log");
        } else {
            result.setTimestamp(LocalDateTime.now());
            result.setLogLevel(LogLevel.INFO);
            result.setServerName(serverNameFallback);
            result.setServiceName("CoreSystem");
            result.setMessage(logLine.trim());
        }

        // Try extracting transaction ID, phone, account, amount if present in message
        String msg = result.getMessage();
        if (msg != null) {
            Matcher txM = TX_PATTERN.matcher(msg);
            if (txM.find()) {
                result.setTransactionId(txM.group(1));
            }

            Matcher phoneM = PHONE_PATTERN.matcher(msg);
            if (phoneM.find()) {
                result.setPhoneNumber(phoneM.group(1));
            }

            Matcher accM = ACC_PATTERN.matcher(msg);
            if (accM.find()) {
                result.setAccountNumber(accM.group(1));
            }

            Matcher amtM = AMT_PATTERN.matcher(msg);
            if (amtM.find()) {
                try {
                    result.setAmount(new BigDecimal(amtM.group(1)));
                } catch (Exception ignored) {
                }
            }
        }

        if (result.getServerName() != null && result.getServerName().contains("t24")) {
            result.setChannel("T24_CORE");
        }

        return result;
    }

    private LocalDateTime parseTimestamp(String text) {
        if (text == null || text.isBlank()) {
            return LocalDateTime.now();
        }
        try {
            return LocalDateTime.parse(text.trim(), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"));
        } catch (DateTimeParseException e1) {
            try {
                return LocalDateTime.parse(text.trim(), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            } catch (DateTimeParseException e2) {
                return LocalDateTime.now();
            }
        }
    }

    private LogLevel parseLogLevel(String text) {
        if (text == null) return LogLevel.INFO;
        String clean = text.trim().toUpperCase();
        try {
            return LogLevel.valueOf(clean);
        } catch (Exception e) {
            if (clean.contains("CRIT") || clean.contains("FATAL")) return LogLevel.CRITICAL;
            if (clean.contains("ERR") || clean.contains("FAIL")) return LogLevel.ERROR;
            if (clean.contains("WARN")) return LogLevel.WARN;
            return LogLevel.INFO;
        }
    }
}
