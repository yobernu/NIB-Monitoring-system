package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.service.parser.NodeContext;
import com.nibbank.monitor.service.parser.ParsedLogResult;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * A parsed log entry waiting to be written, plus its position in the source file ({@code lineNumber} = last
 * physical line of the entry, {@code byteOffset} = bytes consumed up to and including it).
 * <p>
 * The file's node is authoritative: the stored server name and IP come from the node, never from the line; the
 * channel comes from the node profile when it has one. Entities are built fresh by {@link #toEntity(boolean)} for
 * every write attempt, so a retried chunk never reuses identifiers or state from a rolled-back transaction. Values
 * are clipped to their column sizes so that one oversized field cannot fail a whole chunk.
 */
public final class PreparedLine {

    /** MySQL TEXT holds 65,535 bytes; 16,000 characters fit even at 4 bytes per character. */
    static final int MAX_TEXT = 16_000;
    private static final String TRUNCATED = " …[truncated]";
    /** What the formats themselves write for "no value"; stored when a source gives no component name. */
    static final String NO_SERVICE = "-";

    private final ParsedLogResult parsed;
    private final NodeContext node;
    private final LocalDateTime receivedAt;
    private final long lineNumber;
    private final long byteOffset;

    public PreparedLine(ParsedLogResult parsed, NodeContext node, LocalDateTime receivedAt, long lineNumber, long byteOffset) {
        this.parsed = Objects.requireNonNull(parsed);
        this.node = Objects.requireNonNull(node);
        this.receivedAt = receivedAt;
        this.lineNumber = lineNumber;
        this.byteOffset = byteOffset;
        if (parsed.getTimestamp() == null || parsed.getLogLevel() == null) {
            throw new IllegalArgumentException("A parsed entry always has a timestamp and a level");
        }
    }

    public long lineNumber() {
        return lineNumber;
    }

    public long byteOffset() {
        return byteOffset;
    }

    public LocalDateTime receivedAt() {
        return receivedAt;
    }

    public NodeContext node() {
        return node;
    }

    public LogEntry toEntity(boolean isOnline) {
        ParsedLogResult p = parsed;
        LogEntry e = new LogEntry();
        e.setTimestamp(p.getTimestamp());
        e.setLogLevel(p.getLogLevel());
        e.setServerName(clip(node.name(), 100));
        e.setServerIp(clip(node.ipAddress(), 45));
        e.setServiceName(clip(p.getServiceName() != null ? p.getServiceName() : NO_SERVICE, 100));
        e.setMessage(clipText(p.getMessage() != null ? p.getMessage() : ""));
        e.setExceptionDetails(clipText(p.getExceptionDetails()));
        e.setRawLog(clipText(p.getRawLog()));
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
        // A channel says how a transaction reached the bank, so only a line that belongs to one can carry it. This
        // is the candidate: correlation then gives every line of the transaction the channel of its first hop.
        // A channel written into the line beats the node's, which is only a default for everything it delivers.
        boolean hasTransaction = p.getTransactionId() != null && !p.getTransactionId().isBlank();
        e.setChannel(hasTransaction ? clip(p.getChannel() != null ? p.getChannel() : node.channel(), 50) : null);
        e.setResponseCode(clip(p.getResponseCode(), 20));
        e.setHopSequence(p.getHopSequence());
        e.setIsOnline(isOnline);
        e.setReasonText(clip(p.getReasonText(), 255));
        return e;
    }

    static String clip(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    static String clipText(String value) {
        return value == null || value.length() <= MAX_TEXT ? value : value.substring(0, MAX_TEXT - TRUNCATED.length()) + TRUNCATED;
    }
}
