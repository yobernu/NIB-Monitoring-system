package com.nibbank.monitor.service.parser;

/** Either a parsed entry or the reason it was skipped (skipped entries are counted, never stored with guessed values). */
public record ParseOutcome(ParsedLogResult result, String skipReason) {

    public static final String UNPARSEABLE_TIMESTAMP = "UNPARSEABLE_TIMESTAMP";
    public static final String UNRECOGNISED_FORMAT = "UNRECOGNISED_FORMAT";

    public static ParseOutcome parsed(ParsedLogResult result) {
        return new ParseOutcome(result, null);
    }

    public static ParseOutcome skipped(String reason) {
        return new ParseOutcome(null, reason);
    }

    public boolean isParsed() {
        return result != null;
    }
}
