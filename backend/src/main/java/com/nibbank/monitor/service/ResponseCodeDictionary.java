package com.nibbank.monitor.service;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reference meanings of the payment response codes seen in Nib's logs:
 * ISO 8583 response codes (card / switch, e.g. EthSwitch) and ISO 20022 transaction status and
 * reason codes (IPS / pacs.002). Used by the operations assistant to explain codes to support staff.
 */
public final class ResponseCodeDictionary {

    public record CodeInfo(String code, String scheme, String meaning, String action) {
    }

    /** What a response / status code says about the transaction. */
    public enum Outcome { SUCCESS, FAILURE, PENDING, UNKNOWN }

    private static final java.util.Set<String> SUCCESS_CODES = java.util.Set.of(
        "00", "000", "0", "08", "10", "11", "16", "ACSC", "ACCC", "SUCCESS", "SUCCESSFUL", "SETTLED", "COMPLETED", "APPROVED");
    private static final java.util.Set<String> PENDING_CODES = java.util.Set.of(
        "ACSP", "ACCP", "ACTC", "ACWC", "PDNG", "RCVD", "PENDING", "PROCESSING", "IN_PROGRESS");
    private static final java.util.Set<String> FAILURE_WORDS = java.util.Set.of(
        "RJCT", "REJECTED", "FAILED", "FAILURE", "ERROR", "DECLINED", "TIMEOUT", "TIMED_OUT", "CANCELLED", "CANC");

    private static final Map<String, CodeInfo> CODES = new LinkedHashMap<>();

    private static void iso8583(String code, String meaning, String action) {
        CODES.put(code, new CodeInfo(code, "ISO 8583 response code", meaning, action));
    }

    private static void status(String code, String meaning, String action) {
        CODES.put(code, new CodeInfo(code, "ISO 20022 transaction status", meaning, action));
    }

    private static void reason(String code, String meaning, String action) {
        CODES.put(code, new CodeInfo(code, "ISO 20022 reason code", meaning, action));
    }

    static {
        iso8583("00", "Approved / completed successfully", "No action needed.");
        iso8583("01", "Refer to card issuer", "Ask the customer to contact the issuing bank.");
        iso8583("03", "Invalid merchant", "Check the merchant / acquirer configuration.");
        iso8583("05", "Do not honour", "Issuer declined without a specific reason; customer should contact their bank.");
        iso8583("12", "Invalid transaction", "Verify the transaction type is allowed for this channel.");
        iso8583("13", "Invalid amount", "Check amount formatting and limits.");
        iso8583("14", "Invalid card / account number", "Verify the account number; possible mistyped beneficiary.");
        iso8583("30", "Format error", "Inspect the message format on the ESB / switch hop.");
        iso8583("41", "Lost card – pick up", "Escalate to card operations / fraud desk.");
        iso8583("43", "Stolen card – pick up", "Escalate to card operations / fraud desk.");
        iso8583("51", "Insufficient funds", "Customer balance too low; no system fault.");
        iso8583("54", "Expired card", "Customer needs a replacement card.");
        iso8583("55", "Incorrect PIN", "Customer entered a wrong PIN; repeated failures may block the card.");
        iso8583("57", "Transaction not permitted to cardholder", "Check product restrictions on the account.");
        iso8583("58", "Transaction not permitted to terminal", "Check terminal / channel configuration.");
        iso8583("61", "Exceeds withdrawal amount limit", "Customer exceeded the daily amount limit.");
        iso8583("62", "Restricted card", "Check card restrictions with card operations.");
        iso8583("65", "Exceeds withdrawal frequency limit", "Customer exceeded the daily transaction count.");
        iso8583("75", "Allowable PIN tries exceeded", "PIN blocked; customer must reset the PIN.");
        iso8583("91", "Issuer or switch inoperative", "Check connectivity to EthSwitch / the issuer; consider a network alert.");
        iso8583("94", "Duplicate transmission", "Possible retry duplicate; reconcile before re-sending.");
        iso8583("96", "System malfunction", "Technical failure; check the switch / core banking logs around this time.");

        status("ACSC", "Accepted – settlement completed", "Funds settled; no action needed.");
        status("ACSP", "Accepted – settlement in process", "Wait for final settlement status.");
        status("ACCP", "Accepted – customer profile checks passed", "In progress; wait for settlement.");
        status("ACTC", "Accepted – technical validation passed", "In progress; wait for further status.");
        status("PDNG", "Pending", "Not final; monitor until ACSC or RJCT.");
        status("RJCT", "Rejected", "Look at the accompanying reason code to find the cause.");

        reason("AC01", "Incorrect account number", "Beneficiary account format/number is wrong.");
        reason("AC04", "Closed account", "Beneficiary account is closed.");
        reason("AC06", "Blocked account", "Account is blocked; refer to account operations.");
        reason("AG01", "Transaction forbidden", "Not allowed on this account type.");
        reason("AM04", "Insufficient funds", "Debtor balance too low.");
        reason("AM05", "Duplication", "Duplicate payment detected.");
        reason("BE04", "Missing creditor address", "Incomplete beneficiary details.");
        reason("DUPL", "Duplicate payment", "Reconcile before re-sending.");
        reason("FF01", "Invalid file / message format", "Inspect the ISO 20022 message produced by the ESB.");
        reason("MS03", "Reason not specified", "Contact the counterparty bank for details.");
        reason("NARR", "Narrative – see remittance text", "Read the free-text reason in the message.");
        reason("RR04", "Regulatory reason", "Compliance hold; refer to compliance.");
        reason("TM01", "Cut-off time exceeded", "Received after cut-off; will be processed next window.");
    }

    private static final Pattern CODE_TOKEN = Pattern.compile("\\b([A-Z]{4}|[A-Z]{2}\\d{2}|\\d{2})\\b");

    private ResponseCodeDictionary() {
    }

    public static Optional<CodeInfo> lookup(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(CODES.get(code.trim().toUpperCase(Locale.ROOT)));
    }

    /**
     * Outcome of an ISO 8583 response code (00/08/10/11/16 approved, any other two-digit code declined), an ISO 20022
     * status (ACSC/ACCC settled, ACSP/ACCP/ACTC/PDNG pending, RJCT rejected; a reason code implies rejection), or a
     * plain status word used by channel APIs. Unknown values are UNKNOWN, never guessed.
     */
    public static Outcome outcomeOf(String code) {
        if (code == null || code.isBlank()) {
            return Outcome.UNKNOWN;
        }
        String c = code.trim().toUpperCase(Locale.ROOT);
        if (SUCCESS_CODES.contains(c)) {
            return Outcome.SUCCESS;
        }
        if (PENDING_CODES.contains(c)) {
            return Outcome.PENDING;
        }
        if (FAILURE_WORDS.contains(c)) {
            return Outcome.FAILURE;
        }
        if (c.matches("\\d{2}")) {
            return Outcome.FAILURE; // ISO 8583: everything that is not an approval is a decline
        }
        CodeInfo info = CODES.get(c);
        if (info != null && info.scheme().startsWith("ISO 20022 reason")) {
            return Outcome.FAILURE;
        }
        return Outcome.UNKNOWN;
    }

    /** Finds the first known code mentioned in free text ("explain code 51", "what is RJCT?"). */
    public static Optional<CodeInfo> findInText(String text) {
        if (text == null) {
            return Optional.empty();
        }
        Matcher m = CODE_TOKEN.matcher(text.toUpperCase(Locale.ROOT));
        while (m.find()) {
            Optional<CodeInfo> info = lookup(m.group(1));
            if (info.isPresent()) {
                return info;
            }
        }
        return Optional.empty();
    }
}
