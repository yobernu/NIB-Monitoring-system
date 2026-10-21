package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.entity.LogLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class PipeDelimitedParser implements LogParser {

    private static final Logger log = LoggerFactory.getLogger(PipeDelimitedParser.class);
    private static final Pattern PIPE_SPLIT = Pattern.compile("\\s*\\|\\s*");
    private static final Pattern TX_PATTERN = Pattern.compile("(TX-[A-Za-z0-9_-]+|FT[0-9A-Za-z]+)");
    private static final Pattern PHONE_PATTERN = Pattern.compile("(\\+?251[0-9]{9}|09[0-9]{8}|07[0-9]{8})");
    private static final Pattern ACC_PATTERN = Pattern.compile("(?:Account|Acc|A/C|acc):?\\s*([0-9]{10,16})", Pattern.CASE_INSENSITIVE);

    private static final DateTimeFormatter[] DATE_FORMATTERS = new DateTimeFormatter[]{
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSS"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ISO_LOCAL_DATE_TIME,
        DateTimeFormatter.ISO_DATE_TIME
    };

    @Override
    public boolean supports(String logLine, String serverFormat) {
        if (logLine == null || logLine.isBlank()) {
            return false;
        }
        if (com.nibbank.monitor.service.LogIngestionService.isInfrastructureNoise(logLine)) {
            return false;
        }
        // Valid pipe-delimited logs (both .NET NLog and NiB standard) contain at least 3 pipes
        long pipeCount = logLine.chars().filter(ch -> ch == '|').count();
        return pipeCount >= 3;
    }

    @Override
    public ParsedLogResult parse(String logLine, String serverNameFallback) {
        if (logLine == null || logLine.isBlank()) {
            return null;
        }

        String[] tokens = PIPE_SPLIT.split(logLine.trim());
        if (tokens.length < 4) {
            return null;
        }

        ParsedLogResult result = new ParsedLogResult();
        result.setRawLog(logLine);

        // 1. Timestamp
        result.setTimestamp(parseTimestamp(tokens[0]));

        // Check if token[1] is an eventId integer and token[2] is the LogLevel (standard .NET NLog format)
        boolean isNlogEventFormat = tokens.length >= 5 && isNumeric(tokens[1]) && isLogLevelString(tokens[2]);

        if (isNlogEventFormat) {
            // NLog Format: TIME | EVENT_ID | LEVEL | LOGGER | MESSAGE
            result.setLogLevel(parseLogLevel(tokens[2]));
            result.setServerName(serverNameFallback != null ? serverNameFallback : "nib-superapp-srv01");
            result.setServiceName(cleanField(tokens[3]));

            StringBuilder sb = new StringBuilder();
            for (int i = 4; i < tokens.length; i++) {
                if (i > 4) sb.append(" | ");
                sb.append(tokens[i]);
            }
            result.setMessage(sb.length() > 0 ? sb.toString() : "NLog operational event");
        } else {
            // Standard NiB Pipe-delimited Format:
            // tokens[1] = Level
            // tokens[2] = Server
            // tokens[3] = Service
            result.setLogLevel(parseLogLevel(tokens[1]));
            String server = cleanField(tokens[2]);
            result.setServerName(server != null ? server : serverNameFallback);
            result.setServiceName(cleanField(tokens[3]));

            // Full transactional log (>= 9 tokens)
            // 0: Time, 1: Level, 2: Server, 3: Service, 4: TxId, 5: Phone, 6: Account, 7: Amount, 8: Message, 9: Exception
            if (tokens.length >= 9) {
                result.setTransactionId(cleanField(tokens[4]));
                result.setPhoneNumber(cleanField(tokens[5]));
                result.setAccountNumber(cleanField(tokens[6]));
                result.setAmount(parseBigDecimal(tokens[7]));
                result.setMessage(tokens[8]);

                if (tokens.length >= 10) {
                    result.setExceptionDetails(cleanField(tokens[9]));
                }
            } else {
                // System / Infra log (4 to 8 tokens)
                StringBuilder sb = new StringBuilder();
                for (int i = 4; i < tokens.length; i++) {
                    if (i > 4) sb.append(" | ");
                    sb.append(tokens[i]);
                }
                result.setMessage(sb.length() > 0 ? sb.toString() : "System event");
            }
        }

        // Try extracting transaction ID, phone, account from message if not already set
        if (result.getTransactionId() == null && result.getMessage() != null) {
            Matcher txM = TX_PATTERN.matcher(result.getMessage());
            if (txM.find()) {
                result.setTransactionId(txM.group(1));
            }
        }
        if (result.getPhoneNumber() == null && result.getMessage() != null) {
            Matcher phoneM = PHONE_PATTERN.matcher(result.getMessage());
            if (phoneM.find()) {
                result.setPhoneNumber(phoneM.group(1));
            }
        }
        if (result.getAccountNumber() == null && result.getMessage() != null) {
            Matcher accM = ACC_PATTERN.matcher(result.getMessage());
            if (accM.find()) {
                result.setAccountNumber(accM.group(1));
            }
        }

        result.setChannel("SUPERAPP");
        return result;
    }

    private boolean isNumeric(String str) {
        if (str == null || str.isBlank()) return false;
        return str.chars().allMatch(Character::isDigit);
    }

    private boolean isLogLevelString(String str) {
        if (str == null) return false;
        String clean = str.trim().toUpperCase();
        return clean.equals("INFO") || clean.equals("DEBUG") || clean.equals("WARN") ||
               clean.equals("WARNING") || clean.equals("ERROR") || clean.equals("CRITICAL") ||
               clean.equals("TRACE") || clean.equals("FATAL");
    }

    private LocalDateTime parseTimestamp(String text) {
        if (text == null || text.isBlank()) {
            return LocalDateTime.now();
        }
        String cleaned = text.trim();
        for (DateTimeFormatter dtf : DATE_FORMATTERS) {
            try {
                return LocalDateTime.parse(cleaned, dtf);
            } catch (DateTimeParseException ignored) {
            }
        }
        return LocalDateTime.now();
    }

    private LogLevel parseLogLevel(String text) {
        if (text == null || text.isBlank()) {
            return LogLevel.INFO;
        }
        String clean = text.trim().toUpperCase();
        try {
            return LogLevel.valueOf(clean);
        } catch (IllegalArgumentException e) {
            if (clean.contains("ERR") || clean.contains("FAIL")) return LogLevel.ERROR;
            if (clean.contains("WARN")) return LogLevel.WARN;
            if (clean.contains("CRIT") || clean.contains("FATAL")) return LogLevel.CRITICAL;
            if (clean.contains("DEBUG") || clean.contains("TRACE")) return LogLevel.INFO;
            return LogLevel.INFO;
        }
    }

    private String cleanField(String val) {
        if (val == null || val.isBlank() || "-".equals(val.trim())) {
            return null;
        }
        return val.trim();
    }

    private BigDecimal parseBigDecimal(String val) {
        if (val == null || val.isBlank()) return null;
        try {
            String clean = val.replaceAll("[^0-9.]", "");
            return clean.isEmpty() ? null : new BigDecimal(clean);
        } catch (Exception e) {
            return null;
        }
    }
}
