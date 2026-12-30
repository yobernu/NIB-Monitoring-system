package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.util.Amounts;
import com.nibbank.monitor.util.TransactionRefs;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Business fields from the body of an entry — first line and continuation lines together — shared by every
 * format: ISO 20022 messages (pacs.008/pacs.002, possibly HTML-escaped and pretty-printed), WSO2 JSON payloads,
 * flat XML tags and free text. A field already set by the format's header (e.g. a positional pipe token) is never
 * overwritten. Nothing is invented: a value that is not in the text stays null.
 */
public final class PayloadFieldExtractor {

    private static final String NS = "(?:[A-Za-z0-9_]+:)?";
    private static final int F = Pattern.DOTALL;

    /** Explicit transaction-reference elements/keys; their value is taken as is (when it looks like an identifier). */
    private static final Pattern REF_TAG = Pattern.compile("<" + NS + "(?:OrgnlTxId|OrgnlEndToEndId|EndToEndId|TxId|nibTransactionNumber|TransactionId|TxnId)>\\s*([A-Za-z0-9_.:;-]{3,100})\\s*</");
    private static final Pattern REF_JSON = Pattern.compile("\"(?:nibTransactionNumber|transactionId|txId|transactionRef|ftReference)\"\\s*:\\s*\"([A-Za-z0-9_.:;-]{3,100})\"");
    /** Correlation ids that are only a transaction key when they hold a T24 FT reference. */
    private static final Pattern REQUEST_ID = Pattern.compile("\"(?:requestId|correlationId)\"\\s*:\\s*\"([A-Za-z0-9_.:;-]{3,100})\"");
    private static final Pattern IPS_MSG = Pattern.compile("<" + NS + "(?:MsgId|OrgnlMsgId|BizMsgIdr)>\\s*([^<\\s]{1,100})\\s*</");

    /**
     * The customer-facing channel a transaction came in through (USSD, the mobile app, an ATM, an agent …), when
     * the node writes one into the entry. A line that carries its own channel is more specific than the channel
     * configured on the node, which is the same for every entry that node delivers.
     */
    private static final Pattern CHANNEL_TAG = Pattern.compile(
        "<" + NS + "(?:Channel|ChannelId|ChannelCode|ChannelType|ChnlTp|DlvryChanl)>\\s*([A-Za-z0-9_ -]{2,50})\\s*</");
    private static final Pattern CHANNEL_JSON = Pattern.compile(
        "\"(?:channel|channelId|channelCode|channelType|sourceChannel|deliveryChannel|initiatingChannel)\"\\s*:\\s*\"([A-Za-z0-9_ -]{2,50})\"");
    /**
     * Plain-text forms such as {@code Channel: USSD}, {@code channel=MOBILE_APP} or {@code [CHANNEL=ATM]}.
     * One word only: in running text there is nothing to mark where the value ends, so
     * {@code channel: internet banking failed} must not swallow the rest of the sentence. A multi-word channel
     * has to come from an element or a JSON key, where the value has a boundary.
     */
    private static final Pattern CHANNEL_TEXT = Pattern.compile(
        "(?i)\\bchannel\\s*[:=]\\s*\\[?([A-Za-z0-9_-]{2,50})");
    private static final Pattern TX_STATUS = Pattern.compile("<" + NS + "(?:TxSts|GrpSts)>\\s*([A-Za-z]{4})\\s*</");
    private static final Pattern JSON_STATUS = Pattern.compile("\"(?:txStatus|transactionStatus|status)\"\\s*:\\s*\"([A-Za-z_]{2,20})\"");
    private static final Pattern RESPONSE_CODE = Pattern.compile(
        "<" + NS + "(?:ResponseCode|RspCode|StatusCode|ResultCode)>\\s*([A-Za-z0-9]{1,10})\\s*</"
            + "|\"(?:resultCode|responseCode|rspCode|statusCode)\"\\s*:\\s*\"?([A-Za-z0-9]{1,10})\"?"
            + "|\\b(?:resultcode|responsecode|response_code|rc)\\s*[=:]\\s*([A-Za-z0-9]{1,10})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern REASON_CODE = Pattern.compile(within("Rsn", "(?:Cd|Prtry)") + "\\s*([A-Za-z0-9]{1,35})\\s*</", F);
    private static final Pattern REASON_TEXT = Pattern.compile("<" + NS + "AddtlInf>\\s*([^<]{1,200})\\s*</");
    private static final Pattern ISO_AMOUNT = Pattern.compile("<" + NS + "(?:IntrBkSttlmAmt|InstdAmt|TtlIntrBkSttlmAmt)([^>]*)>\\s*([0-9.,]{1,25})\\s*</");
    private static final Pattern CCY_ATTR = Pattern.compile("Ccy=\"([A-Z]{3})\"");
    private static final Pattern TAG_AMOUNT = Pattern.compile("<" + NS + "(?:Amount|Amt|TxnAmount)>\\s*(-?[0-9.,]{1,25})\\s*</");
    private static final Pattern JSON_AMOUNT = Pattern.compile("\"(?:amount|amt|transactionAmount)\"\\s*:\\s*\"?(-?[0-9][0-9.,]{0,24})\"?");
    private static final Pattern TEXT_AMOUNT = Pattern.compile("(?i)\\b(?:amount|amt|debited|credited)\\b[:=]?\\s*(?:ETB\\s*)?(-?[0-9][0-9,]*\\.[0-9]{1,2})\\b");
    private static final Pattern CURRENCY = Pattern.compile("<" + NS + "(?:Currency|Ccy)>\\s*([A-Z]{3})\\s*</|\"currency\"\\s*:\\s*\"([A-Z]{3})\"");
    private static final Pattern DEBTOR_ACCOUNT = Pattern.compile(within("DbtrAcct", "Id") + "\\s*([0-9]{8,20})\\s*</", F);
    private static final Pattern CREDITOR_ACCOUNT = Pattern.compile(within("CdtrAcct", "Id") + "\\s*([0-9]{8,20})\\s*</", F);
    private static final Pattern SOURCE_ACCOUNT_KEY = Pattern.compile(
        "<" + NS + "(?:SenderAccount|SourceAccount|AccountNumber|DebitAccount|Account)>\\s*([0-9]{8,20})\\s*</"
            + "|\"(?:accountNumber|senderAccount|sourceAccount|debitAccount|fromAccount)\"\\s*:\\s*\"([0-9]{8,20})\"");
    private static final Pattern CREDITOR_ACCOUNT_KEY = Pattern.compile(
        "<" + NS + "(?:ReceiverAccount|CreditorAccount|DestinationAccount|CreditAccount)>\\s*([0-9]{8,20})\\s*</"
            + "|\"(?:receiverAccount|creditorAccount|destinationAccount|creditAccount|toAccount|beneficiaryAccount)\"\\s*:\\s*\"([0-9]{8,20})\"");
    private static final Pattern TEXT_ACCOUNT = Pattern.compile("(?i)\\b(?:account|acc|a/c)\\b:?\\s*([0-9]{10,16})\\b");
    private static final Pattern PHONE_KEY = Pattern.compile("<" + NS + "(?:PhoneNumber|Msisdn|MobileNumber)>\\s*(\\+?[0-9]{9,13})\\s*</"
        + "|\"(?:phoneNumber|phone|msisdn|mobileNumber)\"\\s*:\\s*\"(\\+?[0-9]{9,13})\"");
    private static final Pattern TEXT_PHONE = Pattern.compile("(?<![0-9+])(\\+?2519[0-9]{8}|\\+?2517[0-9]{8}|09[0-9]{8}|07[0-9]{8})(?![0-9])");
    private static final Pattern DEBTOR_NAME = Pattern.compile(within("Dbtr", "Nm") + "\\s*([^<]{1,150})\\s*</", F);
    private static final Pattern CREDITOR_NAME = Pattern.compile(within("Cdtr", "Nm") + "\\s*([^<]{1,150})\\s*</", F);
    private static final Pattern SENDER_BANK = Pattern.compile(within("InstgAgt", "(?:BICFI|Id|MmbId)") + "\\s*([A-Z0-9]{4,12})\\s*</", F);
    private static final Pattern RECEIVER_BANK = Pattern.compile(within("InstdAgt", "(?:BICFI|Id|MmbId)") + "\\s*([A-Z0-9]{4,12})\\s*</", F);
    private static final Pattern REMARKS = Pattern.compile("<" + NS + "Ustrd>\\s*([^<]{1,255})\\s*</");
    private static final Pattern EXCEPTION = Pattern.compile("<" + NS + "(?:Exception|ExceptionDetails|StackTrace)>\\s*([^<]{1,4000})\\s*</");
    private static final Pattern MESSAGE = Pattern.compile("<" + NS + "(?:Message|Msg|Description)>\\s*([^<]{1,2000})\\s*</");

    private PayloadFieldExtractor() {
    }

    /**
     * {@code <outer> ... <inner>} where the inner element lies inside the outer one (not after its closing tag)
     * and at most 2,000 characters in: an element is never taken from a different block of the message.
     */
    private static String within(String outer, String inner) {
        return "<" + NS + outer + "(?:\\s[^>]*)?>(?:(?!</" + NS + outer + ">).){0,2000}?<" + NS + inner + ">";
    }

    /** HTML-escaped payloads (WSO2 logs messages as &lt;...&gt;) are unescaped before matching. */
    /**
     * The channel code in this entry, normalised the way node channels are written: upper case, words joined with
     * underscores, letters, digits and underscores only ({@code Mobile App} and {@code mobile-app} both become
     * {@code MOBILE_APP}). Null when the text names no channel or names one that is not a code.
     */
    static String channel(String text, boolean xml, boolean json) {
        String raw = null;
        if (xml) {
            raw = first(CHANNEL_TAG, text);
        }
        if (raw == null && json) {
            raw = first(CHANNEL_JSON, text);
        }
        if (raw == null) {
            raw = first(CHANNEL_TEXT, text);
        }
        return normaliseChannel(raw);
    }

    static String normaliseChannel(String raw) {
        if (raw == null) {
            return null;
        }
        String code = raw.strip().replaceAll("[\\s-]+", "_").toUpperCase(Locale.ROOT);
        return code.matches("[A-Z0-9_]{2,50}") ? code : null;
    }

    public static String unescape(String text) {
        if (text == null || text.indexOf('&') < 0) {
            return text;
        }
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }

    public static void extract(String body, ParsedLogResult r) {
        if (body == null || body.isBlank()) {
            return;
        }
        String text = unescape(body);
        // Cheap pre-checks: a pattern only runs when the text can contain what it looks for (most entries are plain
        // text, and SuperApp alone delivers millions of entries a day)
        String lower = text.toLowerCase(Locale.ROOT);
        boolean xml = text.indexOf('<') >= 0;
        boolean json = text.indexOf('"') >= 0;

        if (r.getTransactionId() == null) {
            r.setTransactionId(transactionReference(text, lower, xml, json));
        }
        if (xml && (text.contains("MsgId") || text.contains("BizMsgIdr"))) {
            setIfNull(r.getIpsMessageId(), first(IPS_MSG, text), r::setIpsMessageId);
        }
        if (lower.contains("channel") || lower.contains("chnltp") || lower.contains("dlvrychanl")) {
            setIfNull(r.getChannel(), channel(text, xml, json), r::setChannel);
        }
        String isoStatus = xml && (text.contains("TxSts") || text.contains("GrpSts")) ? first(TX_STATUS, text) : null;
        if (isoStatus != null) {
            r.setExecutionStatus(isoStatus.toUpperCase(Locale.ROOT));
        } else if (json && lower.contains("status\"")) {
            setIfNull(r.getExecutionStatus(), first(JSON_STATUS, text), r::setExecutionStatus);
        }
        if (lower.contains("code") || lower.contains("rc=") || lower.contains("rc:") || lower.contains("rc =")) {
            setIfNull(r.getResponseCode(), first(RESPONSE_CODE, text), r::setResponseCode);
        }
        if (r.getReasonText() == null && xml && (text.contains("Rsn>") || text.contains("AddtlInf"))) {
            String code = first(REASON_CODE, text);
            String extra = first(REASON_TEXT, text);
            if (code != null || extra != null) {
                r.setReasonText(code == null ? extra.trim() : extra == null ? code : code + ": " + extra.trim());
            }
        }

        if (r.getAmount() == null && xml && text.contains("Amt")) {
            Matcher iso = ISO_AMOUNT.matcher(text);
            if (iso.find()) {
                Amounts.parse(iso.group(2)).ifPresent(r::setAmount);
                Matcher ccy = CCY_ATTR.matcher(iso.group(1));
                if (ccy.find() && r.getCurrency() == null) {
                    r.setCurrency(ccy.group(1));
                }
            }
        }
        if (r.getAmount() == null && xml && (text.contains("Amount>") || text.contains("Amt>"))) {
            amount(first(TAG_AMOUNT, text), r);
        }
        if (r.getAmount() == null && json && (lower.contains("amount\"") || lower.contains("\"amt\""))) {
            amount(first(JSON_AMOUNT, text), r);
        }
        if (r.getAmount() == null && (lower.contains("amount") || lower.contains("amt") || lower.contains("debited") || lower.contains("credited"))) {
            amount(first(TEXT_AMOUNT, text), r);
        }
        if ((xml && (text.contains("Currency>") || text.contains("Ccy>"))) || (json && lower.contains("\"currency\""))) {
            setIfNull(r.getCurrency(), first(CURRENCY, text), r::setCurrency);
        }

        boolean accountWord = lower.contains("acc") || lower.contains("a/c");
        if (xml && text.contains("DbtrAcct")) {
            setIfNull(r.getAccountNumber(), first(DEBTOR_ACCOUNT, text), r::setAccountNumber);
        }
        if ((xml || json) && accountWord) {
            setIfNull(r.getAccountNumber(), first(SOURCE_ACCOUNT_KEY, text), r::setAccountNumber);
        }
        if (accountWord) {
            setIfNull(r.getAccountNumber(), first(TEXT_ACCOUNT, text), r::setAccountNumber);
        }
        if (xml && text.contains("CdtrAcct")) {
            setIfNull(r.getCreditorAccount(), first(CREDITOR_ACCOUNT, text), r::setCreditorAccount);
        }
        if ((xml || json) && accountWord) {
            setIfNull(r.getCreditorAccount(), first(CREDITOR_ACCOUNT_KEY, text), r::setCreditorAccount);
        }
        if ((xml || json) && (lower.contains("phone") || lower.contains("msisdn") || lower.contains("mobile"))) {
            setIfNull(r.getPhoneNumber(), first(PHONE_KEY, text), r::setPhoneNumber);
        }
        if (text.contains("251") || text.contains("09") || text.contains("07")) {
            setIfNull(r.getPhoneNumber(), first(TEXT_PHONE, text), r::setPhoneNumber);
        }
        if (xml) {
            if (text.contains("Dbtr")) {
                setIfNull(r.getDebtorName(), first(DEBTOR_NAME, text), r::setDebtorName);
            }
            if (text.contains("Cdtr")) {
                setIfNull(r.getCreditorName(), first(CREDITOR_NAME, text), r::setCreditorName);
            }
            if (text.contains("InstgAgt")) {
                setIfNull(r.getSenderBank(), first(SENDER_BANK, text), r::setSenderBank);
            }
            if (text.contains("InstdAgt")) {
                setIfNull(r.getReceiverBank(), first(RECEIVER_BANK, text), r::setReceiverBank);
            }
            if (text.contains("Ustrd")) {
                setIfNull(r.getRemarks(), first(REMARKS, text), r::setRemarks);
            }
            if (text.contains("Exception>") || text.contains("StackTrace>")) {
                setIfNull(r.getExceptionDetails(), first(EXCEPTION, text), r::setExceptionDetails);
            }
            if (text.contains("Message>") || text.contains("Msg>") || text.contains("Description>")) {
                setIfNull(r.getMessage(), first(MESSAGE, text), r::setMessage);
            }
        }
    }

    private static void amount(String value, ParsedLogResult r) {
        if (value != null) {
            Amounts.parse(value).ifPresent(r::setAmount);
        }
    }

    static String transactionReference(String text) {
        return transactionReference(text, text.toLowerCase(Locale.ROOT), text.indexOf('<') >= 0, text.indexOf('"') >= 0);
    }

    /** FT reference preferred (the key shared by WSO2, EthSwitch and T24), then explicit identifiers, then TX refs. */
    private static String transactionReference(String text, String lower, boolean xml, boolean json) {
        String explicit = xml && (lower.contains("txid>") || lower.contains("endtoendid>") || lower.contains("transactionnumber>")
            || lower.contains("transactionid>") || lower.contains("txnid>")) ? first(REF_TAG, text) : null;
        if (explicit == null && json && (lower.contains("transactionnumber\"") || lower.contains("transactionid\"")
                || lower.contains("txid\"") || lower.contains("transactionref\"") || lower.contains("ftreference\""))) {
            explicit = first(REF_JSON, text);
        }
        boolean mayHaveFt = text.contains("FT");
        String requestFt = mayHaveFt && json && (lower.contains("requestid\"") || lower.contains("correlationid\""))
            ? TransactionRefs.findFt(String.valueOf(first(REQUEST_ID, text))).orElse(null) : null;
        if (explicit != null && TransactionRefs.findFt(explicit).isPresent()) {
            return TransactionRefs.findFt(explicit).get();
        }
        if (requestFt != null) {
            return requestFt;
        }
        String anyFt = mayHaveFt ? TransactionRefs.findFt(text).orElse(null) : null;
        if (anyFt != null) {
            return anyFt;
        }
        if (explicit != null) {
            return explicit.replaceFirst(";\\d+$", "");
        }
        return text.contains("TX") ? TransactionRefs.findTx(text).orElse(null) : null;
    }

    private static String first(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        if (!m.find()) {
            return null;
        }
        for (int g = 1; g <= m.groupCount(); g++) {
            if (m.group(g) != null && !m.group(g).isBlank()) {
                return m.group(g).trim();
            }
        }
        return null;
    }

    private static void setIfNull(Object current, String value, java.util.function.Consumer<String> setter) {
        if (current == null && value != null) {
            setter.accept(value);
        }
    }
}
