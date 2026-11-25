package com.nibbank.monitor.service.ingestion;

/**
 * The file is not in its node's log format (or the format has no parser). Raised before anything of the file is
 * committed, so the job is REJECTED with {@link #reasonCode()} and no partial data is left behind.
 */
public class FormatMismatchException extends RuntimeException {

    public static final String FORMAT_MISMATCH = "FORMAT_MISMATCH";
    public static final String UNSUPPORTED_FORMAT = "UNSUPPORTED_FORMAT";

    private final String reasonCode;

    public FormatMismatchException(String reasonCode, String message) {
        super(message);
        this.reasonCode = reasonCode;
    }

    public String reasonCode() {
        return reasonCode;
    }
}
