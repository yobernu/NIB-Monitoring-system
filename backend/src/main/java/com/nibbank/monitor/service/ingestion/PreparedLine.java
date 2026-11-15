package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.service.parser.ParsedLogResult;

import java.time.LocalDateTime;

/**
 * A parsed log line waiting to be written, plus its position in the source file
 * ({@code lineNumber}, {@code byteOffset} = bytes consumed up to and including this line).
 * <p>
 * Entities are built fresh by {@link #toEntity(boolean)} for every write attempt, so a retried chunk
 * never reuses identifiers or state from a rolled-back transaction. Values are clipped to their column
 * sizes so that one oversized field cannot fail a whole chunk.
 */
public final class PreparedLine {

    /** MySQL TEXT holds 65,535 bytes; 16,000 characters fit even at 4 bytes per character. */
    static final int MAX_TEXT = 16_000;
    private static final String TRUNCATED = " …[truncated]";

    private final ParsedLogResult parsed;
    private final String sourceLine;
    private final String serverNameFallback;
    private final LocalDateTime receivedAt;
    private final long lineNumber;
    private final long byteOffset;

    public PreparedLine(ParsedLogResult parsed, String sourceLine, String serverNameFallback,
                        LocalDateTime receivedAt, long lineNumber, long byteOffset) {
        this.parsed = parsed;
        this.sourceLine = sourceLine;
        this.serverNameFallback = serverNameFallback;
        this.receivedAt = receivedAt;
        this.lineNumber = lineNumber;
        this.byteOffset = byteOffset;
    }

    public long lineNumber() {
        return lineNumber;
    }

    public long byteOffset() {
        return byteOffset;
    }

    public LogEntry toEntity(boolean isOnline) {
        ParsedLogResult p = parsed;
        LogEntry e = new LogEntry();
        e.setTimestamp(p.getTimestamp() != null ? p.getTimestamp() : receivedAt);
        e.setLogLevel(p.getLogLevel() != null ? p.getLogLevel() : LogLevel.INFO);
        e.setServerName(clip(p.getServerName() != null ? p.getServerName() : serverNameFallback, 100));
        e.setServerIp(clip(p.getServerIp(), 45));
        e.setServiceName(clip(p.getServiceName() != null ? p.getServiceName() : "GeneralService", 100));
        e.setMessage(clipText(p.getMessage() != null ? p.getMessage() : ""));
        e.setExceptionDetails(clipText(p.getExceptionDetails()));
        e.setRawLog(clipText(p.getRawLog() != null ? p.getRawLog() : sourceLine));
        e.setTransactionId(clip(p.getTransactionId(), 100));
        e.setPhoneNumber(clip(p.getPhoneNumber(), 30));
        e.setAccountNumber(clip(p.getAccountNumber(), 50));
        e.setCreditorAccount(clip(p.getCreditorAccount(), 50));
        e.setDebtorName(clip(p.getDebtorName(), 150));
        e.setCreditorName(clip(p.getCreditorName(), 150));
        e.setSenderBank(clip(p.getSenderBank(), 50));
        e.setReceiverBank(clip(p.getReceiverBank(), 50));
        e.setIpsMessageId(clip(p.getIpsMessageId(), 100));
        e.setExecutionStatus(clip(p.getExecutionStatus(), 50));
        e.setRemarks(clip(p.getRemarks(), 255));
        e.setAmount(p.getAmount());
        e.setCurrency(clip(p.getCurrency(), 10));
        e.setChannel(clip(p.getChannel(), 50));
        e.setResponseCode(clip(p.getResponseCode(), 20));
        e.setHopSequence(p.getHopSequence());
        e.setIsOnline(isOnline);
        return e;
    }

    static String clip(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    static String clipText(String value) {
        return value == null || value.length() <= MAX_TEXT ? value : value.substring(0, MAX_TEXT - TRUNCATED.length()) + TRUNCATED;
    }
}
