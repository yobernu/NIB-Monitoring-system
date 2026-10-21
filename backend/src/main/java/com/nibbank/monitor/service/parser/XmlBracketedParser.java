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
public class XmlBracketedParser implements LogParser {

    private static final Logger log = LoggerFactory.getLogger(XmlBracketedParser.class);

    // Matches standard [TIMESTAMP] [LEVEL] [SERVER] [SERVICE]
    private static final Pattern BRACKET_PREFIX_PATTERN = Pattern.compile(
        "^\\[([^\\]]+)\\]\\s*\\[([^\\]]+)\\]\\s*\\[([^\\]]+)\\]\\s*\\[([^\\]]+)\\]\\s*(.*)$"
    );

    // Matches WSO2 Carbon format: [2026-07-27 21:20:07,817]  INFO {API_LOGGER...} - ...
    private static final Pattern WSO2_CARBON_PREFIX_PATTERN = Pattern.compile(
        "^\\[([^\\]]+)\\]\\s+([A-Z]+)\\s+\\{([^\\}]+)\\}\\s*(?:-\\s*)?(.*)$"
    );

    // General XML tag extraction pattern: <TagName>Value</TagName>
    private static final Pattern XML_TAG_PATTERN = Pattern.compile("<(?:[a-zA-Z0-9_]+:)?([a-zA-Z0-9_]+)>([^<]*)</");

    // ISO 20022 specific regex patterns
    private static final Pattern ISO_TXID_PATTERN = Pattern.compile(
        "<(?:[a-zA-Z0-9_]+:)?(?:OrgnlTxId|OrgnlEndToEndId|nibTransactionNumber)>([^<]+)</"
    );
    private static final Pattern ISO_MSGID_PATTERN = Pattern.compile(
        "<(?:[a-zA-Z0-9_]+:)?(?:MsgId|OrgnlMsgId|BizMsgIdr)>([^<]+)</"
    );
    private static final Pattern ISO_STATUS_PATTERN = Pattern.compile(
        "<(?:[a-zA-Z0-9_]+:)?TxSts>([^<]+)</"
    );
    private static final Pattern ISO_AMOUNT_PATTERN = Pattern.compile(
        "<(?:[a-zA-Z0-9_]+:)?(?:IntrBkSttlmAmt|InstdAmt)(?:\\s+[^>]*)?>([0-9]+\\.?[0-9]*)</"
    );
    private static final Pattern ISO_CURRENCY_ATTR_PATTERN = Pattern.compile(
        "<(?:[a-zA-Z0-9_]+:)?(?:IntrBkSttlmAmt|InstdAmt)[^>]*Ccy=\"([A-Z]{3})\""
    );
    private static final Pattern ISO_DBTR_ACCT_PATTERN = Pattern.compile(
        "<(?:[a-zA-Z0-9_]+:)?DbtrAcct>.*?<(?:[a-zA-Z0-9_]+:)?Id>([0-9]{8,20})</"
    );
    private static final Pattern ISO_CDTR_ACCT_PATTERN = Pattern.compile(
        "<(?:[a-zA-Z0-9_]+:)?CdtrAcct>.*?<(?:[a-zA-Z0-9_]+:)?Id>([0-9]{8,20})</"
    );
    private static final Pattern ISO_DBTR_NAME_PATTERN = Pattern.compile(
        "<(?:[a-zA-Z0-9_]+:)?Dbtr>.*?<(?:[a-zA-Z0-9_]+:)?Nm>([^<]+)</"
    );
    private static final Pattern ISO_CDTR_NAME_PATTERN = Pattern.compile(
        "<(?:[a-zA-Z0-9_]+:)?Cdtr>.*?<(?:[a-zA-Z0-9_]+:)?Nm>([^<]+)</"
    );
    private static final Pattern ISO_SENDER_BANK_PATTERN = Pattern.compile(
        "<(?:[a-zA-Z0-9_]+:)?InstgAgt>.*?<(?:[a-zA-Z0-9_]+:)?Id>([A-Z0-9]{6,12})</"
    );
    private static final Pattern ISO_RECEIVER_BANK_PATTERN = Pattern.compile(
        "<(?:[a-zA-Z0-9_]+:)?InstdAgt>.*?<(?:[a-zA-Z0-9_]+:)?Id>([A-Z0-9]{6,12})</"
    );
    private static final Pattern ISO_REMARKS_PATTERN = Pattern.compile(
        "<(?:[a-zA-Z0-9_]+:)?Ustrd>([^<]+)</"
    );

    // JSON extraction patterns for WSO2 JSON Payloads
    private static final Pattern JSON_TXID_PATTERN = Pattern.compile(
        "\"(?:nibTransactionNumber|requestId|transactionId|txId)\"\\s*:\\s*\"([^\"]+)\""
    );
    private static final Pattern JSON_PHONE_PATTERN = Pattern.compile(
        "\"(?:phoneNumber|phone|msisdn)\"\\s*:\\s*\"([^\"]+)\""
    );
    private static final Pattern JSON_AMOUNT_PATTERN = Pattern.compile(
        "\"(?:amount|amt)\"\\s*:\\s*([0-9]+\\.?[0-9]*)"
    );
    private static final Pattern JSON_ACCOUNT_PATTERN = Pattern.compile(
        "\"(?:accountNumber|senderAccount|sourceAccount)\"\\s*:\\s*\"([^\"]+)\""
    );
    private static final Pattern JSON_STATUS_PATTERN = Pattern.compile(
        "\"(?:status|txStatus|resultdesc)\"\\s*:\\s*\"([^\"]+)\""
    );

    private static final DateTimeFormatter[] DATE_FORMATTERS = new DateTimeFormatter[]{
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss,SSS"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ISO_LOCAL_DATE_TIME,
        DateTimeFormatter.ISO_OFFSET_DATE_TIME
    };

    @Override
    public boolean supports(String logLine, String serverFormat) {
        if (logLine == null || logLine.isBlank()) {
            return false;
        }
        if (com.nibbank.monitor.service.LogIngestionService.isInfrastructureNoise(logLine)) {
            return false;
        }
        if ("XML_BRACKETED".equalsIgnoreCase(serverFormat)) {
            return true;
        }
        // Matches WSO2 Carbon or XML or bracketed logs
        return (logLine.startsWith("[") && logLine.contains("]")) ||
               logLine.contains("<FPEnvelope") ||
               logLine.contains("&lt;FPEnvelope") ||
               logLine.contains("<document:Document") ||
               logLine.contains("&lt;document:Document") ||
               logLine.contains("<TransactionId>") ||
               logLine.contains("API_LOGGER");
    }

    @Override
    public ParsedLogResult parse(String logLine, String serverNameFallback) {
        if (logLine == null || logLine.isBlank()) {
            return null;
        }

        ParsedLogResult result = new ParsedLogResult();
        result.setRawLog(logLine);

        String trimmed = logLine.trim();
        String body = trimmed;

        Matcher bracketMatcher = BRACKET_PREFIX_PATTERN.matcher(trimmed);
        Matcher wso2Matcher = WSO2_CARBON_PREFIX_PATTERN.matcher(trimmed);

        if (bracketMatcher.find()) {
            result.setTimestamp(parseTimestamp(bracketMatcher.group(1)));
            result.setLogLevel(parseLogLevel(bracketMatcher.group(2)));
            result.setServerName(clean(bracketMatcher.group(3), serverNameFallback));
            result.setServiceName(clean(bracketMatcher.group(4), "ESB-Service"));
            body = bracketMatcher.group(5);
        } else if (wso2Matcher.find()) {
            result.setTimestamp(parseTimestamp(wso2Matcher.group(1)));
            result.setLogLevel(parseLogLevel(wso2Matcher.group(2)));
            result.setServerName(serverNameFallback != null ? serverNameFallback : "nib-wso2-esb01");
            result.setServiceName(clean(wso2Matcher.group(3), "WSO2-API"));
            body = wso2Matcher.group(4);
        } else {
            result.setTimestamp(LocalDateTime.now());
            result.setLogLevel(LogLevel.INFO);
            result.setServerName(serverNameFallback != null ? serverNameFallback : "nib-wso2-esb01");
            result.setServiceName("PaymentGateway");
        }

        // Unescape XML entities if present
        String normalizedBody = body;
        if (normalizedBody.contains("&lt;") || normalizedBody.contains("&gt;")) {
            normalizedBody = normalizedBody
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&amp;", "&");
        }

        // 1. Check for ISO 20022 XML / SOAP Envelope structure
        boolean isIso20022 = normalizedBody.contains("<FPEnvelope") || normalizedBody.contains("<document:") || normalizedBody.contains("<header:");
        if (isIso20022) {
            parseIso20022Envelope(normalizedBody, result);
        }

        // 2. Check for WSO2 JSON Payload structure
        if (normalizedBody.contains("Payload:") || (normalizedBody.contains("{") && normalizedBody.contains("}"))) {
            parseWso2JsonPayload(normalizedBody, result);
        }

        // 3. Fallback to general XML tag matching if financial fields still missing
        if (result.getTransactionId() == null) {
            parseGeneralXmlTags(normalizedBody, result);
        }

        // Default Channel
        if (result.getChannel() == null) {
            if (result.getServerName() != null && result.getServerName().contains("ethswitch")) {
                result.setChannel("ETHSWITCH");
            } else {
                result.setChannel("WSO2_ESB");
            }
        }

        // Set readable message if still null
        if (result.getMessage() == null || result.getMessage().isBlank()) {
            if (result.getTransactionId() != null) {
                String statusStr = result.getExecutionStatus() != null ? result.getExecutionStatus() : "Processed";
                String routingStr = (result.getSenderBank() != null && result.getReceiverBank() != null)
                    ? String.format(" [%s -> %s]", result.getSenderBank(), result.getReceiverBank())
                    : "";
                result.setMessage(String.format("ISO20022 %s %s: Amount %s %s%s",
                    result.getTransactionId(), statusStr,
                    result.getAmount() != null ? result.getAmount() : "N/A",
                    result.getCurrency() != null ? result.getCurrency() : "ETB",
                    routingStr));
            } else {
                String cleanText = normalizedBody.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
                result.setMessage(cleanText.isEmpty() ? "WSO2 Mediation Event" : (cleanText.length() > 250 ? cleanText.substring(0, 250) + "..." : cleanText));
            }
        }

        return result;
    }

    private void parseIso20022Envelope(String body, ParsedLogResult result) {
        // Original Transaction ID
        Matcher txM = ISO_TXID_PATTERN.matcher(body);
        if (txM.find()) {
            result.setTransactionId(txM.group(1).trim());
        }

        // IPS Message ID
        Matcher msgM = ISO_MSGID_PATTERN.matcher(body);
        if (msgM.find()) {
            result.setIpsMessageId(msgM.group(1).trim());
        }

        // Transaction Status (e.g. ACSC, RJCT, PDNG)
        Matcher stsM = ISO_STATUS_PATTERN.matcher(body);
        if (stsM.find()) {
            result.setExecutionStatus(stsM.group(1).trim());
        }

        // Settlement Amount
        Matcher amtM = ISO_AMOUNT_PATTERN.matcher(body);
        if (amtM.find()) {
            result.setAmount(parseBigDecimal(amtM.group(1)));
        }

        // Currency
        Matcher ccyM = ISO_CURRENCY_ATTR_PATTERN.matcher(body);
        if (ccyM.find()) {
            result.setCurrency(ccyM.group(1).trim());
        } else {
            result.setCurrency("ETB");
        }

        // Debtor Account (Sender)
        Matcher dbtrAcctM = ISO_DBTR_ACCT_PATTERN.matcher(body);
        if (dbtrAcctM.find()) {
            result.setAccountNumber(dbtrAcctM.group(1).trim());
        }

        // Creditor Account (Receiver)
        Matcher cdtrAcctM = ISO_CDTR_ACCT_PATTERN.matcher(body);
        if (cdtrAcctM.find()) {
            result.setCreditorAccount(cdtrAcctM.group(1).trim());
        }

        // Debtor Name
        Matcher dbtrNmM = ISO_DBTR_NAME_PATTERN.matcher(body);
        if (dbtrNmM.find()) {
            result.setDebtorName(dbtrNmM.group(1).trim());
        }

        // Creditor Name
        Matcher cdtrNmM = ISO_CDTR_NAME_PATTERN.matcher(body);
        if (cdtrNmM.find()) {
            result.setCreditorName(cdtrNmM.group(1).trim());
        }

        // Sender Bank (e.g. CBEBETAA)
        Matcher sBankM = ISO_SENDER_BANK_PATTERN.matcher(body);
        if (sBankM.find()) {
            result.setSenderBank(sBankM.group(1).trim());
        }

        // Receiver Bank (e.g. NIBIETAA)
        Matcher rBankM = ISO_RECEIVER_BANK_PATTERN.matcher(body);
        if (rBankM.find()) {
            result.setReceiverBank(rBankM.group(1).trim());
        }

        // Remittance Remarks (Ustrd)
        Matcher remM = ISO_REMARKS_PATTERN.matcher(body);
        if (remM.find()) {
            result.setRemarks(remM.group(1).trim());
        }
    }

    private void parseWso2JsonPayload(String body, ParsedLogResult result) {
        Matcher txM = JSON_TXID_PATTERN.matcher(body);
        if (txM.find() && result.getTransactionId() == null) {
            result.setTransactionId(txM.group(1).trim());
        }

        Matcher phoneM = JSON_PHONE_PATTERN.matcher(body);
        if (phoneM.find() && result.getPhoneNumber() == null) {
            result.setPhoneNumber(phoneM.group(1).trim());
        }

        Matcher amtM = JSON_AMOUNT_PATTERN.matcher(body);
        if (amtM.find() && result.getAmount() == null) {
            result.setAmount(parseBigDecimal(amtM.group(1)));
        }

        Matcher accM = JSON_ACCOUNT_PATTERN.matcher(body);
        if (accM.find() && result.getAccountNumber() == null) {
            result.setAccountNumber(accM.group(1).trim());
        }

        Matcher stsM = JSON_STATUS_PATTERN.matcher(body);
        if (stsM.find() && result.getExecutionStatus() == null) {
            result.setExecutionStatus(stsM.group(1).trim());
        }
    }

    private void parseGeneralXmlTags(String body, ParsedLogResult result) {
        Matcher xmlMatcher = XML_TAG_PATTERN.matcher(body);
        StringBuilder freeText = new StringBuilder();

        while (xmlMatcher.find()) {
            String tag = xmlMatcher.group(1).toLowerCase();
            String val = xmlMatcher.group(2).trim();

            switch (tag) {
                case "transactionid", "txid", "tx_id", "nibtransactionnumber" -> {
                    if (result.getTransactionId() == null) result.setTransactionId(val);
                }
                case "senderaccount", "sourceaccount", "accountnumber", "account" -> {
                    if (result.getAccountNumber() == null) result.setAccountNumber(val);
                }
                case "receiveraccount", "destinationaccount", "creditoraccount" -> {
                    if (result.getCreditorAccount() == null) result.setCreditorAccount(val);
                }
                case "phonenumber", "phone", "msisdn" -> {
                    if (result.getPhoneNumber() == null) result.setPhoneNumber(val);
                }
                case "amount", "amt" -> {
                    if (result.getAmount() == null) result.setAmount(parseBigDecimal(val));
                }
                case "currency" -> result.setCurrency(val);
                case "message", "msg", "description" -> {
                    if (result.getMessage() == null) result.setMessage(val);
                }
                case "exception", "exceptiondetails", "stacktrace" -> result.setExceptionDetails(val);
                case "responsecode", "statuscode" -> result.setResponseCode(val);
                case "channel" -> result.setChannel(val);
                case "txsts", "status" -> {
                    if (result.getExecutionStatus() == null) result.setExecutionStatus(val);
                }
                default -> {
                    if (result.getMessage() == null) {
                        freeText.append(tag).append("=").append(val).append(" ");
                    }
                }
            }
        }
    }

    private LocalDateTime parseTimestamp(String text) {
        if (text == null || text.isBlank()) {
            return LocalDateTime.now();
        }
        String cleaned = text.trim().replace(',', '.');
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
            if (clean.contains("CRIT") || clean.contains("FATAL")) return LogLevel.CRITICAL;
            if (clean.contains("ERR") || clean.contains("FAIL")) return LogLevel.ERROR;
            if (clean.contains("WARN")) return LogLevel.WARN;
            return LogLevel.INFO;
        }
    }

    private String clean(String val, String fallback) {
        if (val == null || val.isBlank() || "-".equals(val.trim())) {
            return fallback;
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
