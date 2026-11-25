package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.util.Amounts;
import com.nibbank.monitor.util.TransactionRefs;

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

        if (r.getTransactionId() == null) {
            r.setTransactionId(transactionReference(text));
        }
        setIfNull(r.getIpsMessageId(), first(IPS_MSG, text), r::setIpsMessageId);
        String isoStatus = first(TX_STATUS, text);
        if (isoStatus != null) {
            r.setExecutionStatus(isoStatus.toUpperCase());
        } else {
            setIfNull(r.getExecutionStatus(), first(JSON_STATUS, text), r::setExecutionStatus);
        }
        setIfNull(r.getResponseCode(), first(RESPONSE_CODE, text), r::setResponseCode);
        if (r.getReasonText() == null) {
            String code = first(REASON_CODE, text);
            String extra = first(REASON_TEXT, text);
            if (code != null || extra != null) {
                r.setReasonText(code == null ? extra.trim() : extra == null ? code : code + ": " + extra.trim());
            }
        }

        if (r.getAmount() == null) {
            Matcher iso = ISO_AMOUNT.matcher(text);
            if (iso.find()) {
                Amounts.parse(iso.group(2)).ifPresent(r::setAmount);
                Matcher ccy = CCY_ATTR.matcher(iso.group(1));
                if (ccy.find() && r.getCurrency() == null) {
                    r.setCurrency(ccy.group(1));
                }
            }
        }
        for (Pattern p : new Pattern[] {TAG_AMOUNT, JSON_AMOUNT, TEXT_AMOUNT}) {
            if (r.getAmount() == null) {
                String v = first(p, text);
                if (v != null) {
                    Amounts.parse(v).ifPresent(r::setAmount);
                }
            }
        }
        setIfNull(r.getCurrency(), first(CURRENCY, text), r::setCurrency);

        setIfNull(r.getAccountNumber(), first(DEBTOR_ACCOUNT, text), r::setAccountNumber);
        setIfNull(r.getAccountNumber(), first(SOURCE_ACCOUNT_KEY, text), r::setAccountNumber);
        setIfNull(r.getAccountNumber(), first(TEXT_ACCOUNT, text), r::setAccountNumber);
        setIfNull(r.getCreditorAccount(), first(CREDITOR_ACCOUNT, text), r::setCreditorAccount);
        setIfNull(r.getCreditorAccount(), first(CREDITOR_ACCOUNT_KEY, text), r::setCreditorAccount);
        setIfNull(r.getPhoneNumber(), first(PHONE_KEY, text), r::setPhoneNumber);
        setIfNull(r.getPhoneNumber(), first(TEXT_PHONE, text), r::setPhoneNumber);
        setIfNull(r.getDebtorName(), first(DEBTOR_NAME, text), r::setDebtorName);
        setIfNull(r.getCreditorName(), first(CREDITOR_NAME, text), r::setCreditorName);
        setIfNull(r.getSenderBank(), first(SENDER_BANK, text), r::setSenderBank);
        setIfNull(r.getReceiverBank(), first(RECEIVER_BANK, text), r::setReceiverBank);
        setIfNull(r.getRemarks(), first(REMARKS, text), r::setRemarks);
        setIfNull(r.getExceptionDetails(), first(EXCEPTION, text), r::setExceptionDetails);
        setIfNull(r.getMessage(), first(MESSAGE, text), r::setMessage);
    }

    /** FT reference preferred (the key shared by WSO2, EthSwitch and T24), then explicit identifiers, then TX refs. */
    static String transactionReference(String text) {
        String explicit = first(REF_TAG, text);
        if (explicit == null) {
            explicit = first(REF_JSON, text);
        }
        String requestFt = TransactionRefs.findFt(String.valueOf(first(REQUEST_ID, text))).orElse(null);
        String anyFt = TransactionRefs.findFt(text).orElse(null);
        if (explicit != null && TransactionRefs.findFt(explicit).isPresent()) {
            return TransactionRefs.findFt(explicit).get();
        }
        if (requestFt != null) {
            return requestFt;
        }
        if (anyFt != null) {
            return anyFt;
        }
        if (explicit != null) {
            return explicit.endsWith(";1") ? explicit.substring(0, explicit.length() - 2) : explicit;
        }
        return TransactionRefs.findTx(text).orElse(null);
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
