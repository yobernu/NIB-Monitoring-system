package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.service.parser.LogParser;
import com.nibbank.monitor.service.parser.LogRecord;
import com.nibbank.monitor.service.parser.NodeContext;
import com.nibbank.monitor.service.parser.ParseOutcome;
import com.nibbank.monitor.util.LogSanitizer;
import com.nibbank.monitor.util.SecretRedactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.TreeMap;

/**
 * The database-free part of ingestion: bytes → lines ({@link ByteLineReader}) → entries ({@link LogEntryAssembler})
 * → secret redaction ({@link SecretRedactor}) → the node's parser → noise filter ({@link InfrastructureNoiseFilter})
 * → entries ready to store. Every item read is accounted for exactly once: stored, filtered or skipped (with a
 * reason). After each {@link #advance()} the position {@link #lineNumber()} / {@link #endOffset()} is an entry
 * boundary, safe to commit.
 * <p>
 * Preflight (new files only): when no line in the first {@value #PREFLIGHT_LINES} lines starts an entry, or none of
 * the first {@value #PREFLIGHT_ENTRIES} entries can be parsed, or the whole file ends without one parseable entry,
 * a {@link FormatMismatchException} is thrown. Callers must not commit before {@link #formatConfirmed()}.
 */
public final class EntryStream {

    private static final Logger log = LoggerFactory.getLogger(EntryStream.class);

    static final int PREFLIGHT_LINES = 2000;
    static final int PREFLIGHT_ENTRIES = 200;
    /** Entries stamped further than this in the future are counted as future-dated (usually a wrong node time zone). */
    static final Duration FUTURE_TOLERANCE = Duration.ofMinutes(5);

    public static final String ORPHAN_LINE = "ORPHAN_LINE";
    public static final String PARSER_ERROR = "PARSER_ERROR";

    /** Entry limits; see {@link ByteLineReader} and {@link LogEntryAssembler}. */
    public record Limits(int maxLineBytes, int maxEntryLines, int maxEntryChars) {
        public static Limits defaults() {
            return new Limits(ByteLineReader.DEFAULT_MAX_LINE_BYTES, LogEntryAssembler.DEFAULT_MAX_LINES, LogEntryAssembler.DEFAULT_MAX_CHARS);
        }
    }

    /** Counter increments since the last {@link #takePending()}. */
    public record Pending(long filtered, long skipped, long redacted, long futureDated) {
    }

    private final NodeContext node;
    private final LogParser parser;
    private final Clock clock;
    private final ByteLineReader reader;
    private final LogEntryAssembler assembler;
    private final long startLine;
    private boolean confirmed;

    private PreparedLine current;
    private long lineNumber;
    private long endOffset;

    private long entries;
    private long parsed;
    private long orphans;
    private long filtered;
    private long skipped;
    private long redacted;
    private long futureDated;
    private long pFiltered;
    private long pSkipped;
    private long pRedacted;
    private long pFutureDated;
    private final Map<String, Long> skipReasons = new TreeMap<>();

    /**
     * @param in          positioned at {@code startOffset} (an entry boundary committed earlier, or 0)
     * @param preflight   detect files that are not in the node's format before anything is committed
     */
    public EntryStream(InputStream in, NodeContext node, LogParser parser, Clock clock, Limits limits,
                       long startLine, long startOffset, boolean preflight) {
        this.node = node;
        this.parser = parser;
        this.clock = clock;
        this.reader = new ByteLineReader(in, startOffset, startLine, limits.maxLineBytes());
        this.assembler = new LogEntryAssembler(reader, parser::isEntryStart, limits.maxEntryLines(), limits.maxEntryChars());
        this.startLine = startLine;
        this.lineNumber = startLine;
        this.endOffset = startOffset;
        this.confirmed = !preflight || startOffset > 0;
    }

    /**
     * Reads the next item. Returns false at the end of the stream.
     *
     * @throws FormatMismatchException when the preflight decides the file is not in the node's format
     */
    public boolean advance() throws IOException {
        current = null;
        LogEntryAssembler.Item item = assembler.next();
        if (item == null) {
            if (!confirmed && (entries > 0 || orphans > 0)) {
                throw mismatch("no entry of the file could be read as " + parser.format());
            }
            return false;
        }
        lineNumber = item.lineNumber();
        endOffset = item.endOffset();
        if (item.orphanLines() > 0) {
            orphans += item.orphanLines();
            skip(ORPHAN_LINE, item.orphanLines());
        }
        if (item.record() != null) {
            handle(item.record());
        }
        if (!confirmed) {
            if (parsed > 0) {
                confirmed = true;
            } else if (entries >= PREFLIGHT_ENTRIES) {
                throw mismatch("none of the first " + PREFLIGHT_ENTRIES + " entries could be read as " + parser.format());
            } else if (entries == 0 && lineNumber - startLine >= PREFLIGHT_LINES) {
                throw mismatch("no line in the first " + PREFLIGHT_LINES + " lines starts a " + parser.format() + " entry");
            }
        }
        return true;
    }

    private void handle(LogRecord raw) {
        entries++;
        LogRecord record = raw;
        SecretRedactor.Result redaction = SecretRedactor.redact(raw.text());
        if (redaction.redactions() > 0) {
            record = raw.withText(redaction.text());
            redacted++;
            pRedacted++;
        }
        ParseOutcome outcome;
        try {
            outcome = parser.parse(record, node);
        } catch (RuntimeException e) {
            log.warn("Parser error at line {} of a {} file: {}", record.lineNumber(), parser.format(), LogSanitizer.clean(e.toString()));
            outcome = ParseOutcome.skipped(PARSER_ERROR);
        }
        if (!outcome.isParsed()) {
            skip(outcome.skipReason(), 1);
            return;
        }
        parsed++;
        InfrastructureNoiseFilter.Verdict verdict = InfrastructureNoiseFilter.classify(outcome.result(), node.minLevel());
        if (verdict != InfrastructureNoiseFilter.Verdict.KEEP) {
            filtered++;
            pFiltered++;
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (outcome.result().getTimestamp().isAfter(now.plus(FUTURE_TOLERANCE))) {
            futureDated++;
            pFutureDated++;
        }
        current = new PreparedLine(outcome.result(), node, now, record.lineNumber(), record.endOffset());
    }

    private void skip(String reason, long n) {
        skipped += n;
        pSkipped += n;
        skipReasons.merge(reason, n, Long::sum);
    }

    private FormatMismatchException mismatch(String detail) {
        return new FormatMismatchException(FormatMismatchException.FORMAT_MISMATCH,
            "The file is not in the " + parser.format() + " format registered for " + node.name() + ": " + detail + ".");
    }

    /** The entry to store from the last {@link #advance()}, or null (filtered, skipped, orphan lines). */
    public PreparedLine current() {
        return current;
    }

    public Pending takePending() {
        Pending p = new Pending(pFiltered, pSkipped, pRedacted, pFutureDated);
        pFiltered = 0;
        pSkipped = 0;
        pRedacted = 0;
        pFutureDated = 0;
        return p;
    }

    public boolean formatConfirmed() {
        return confirmed;
    }

    /** Physical lines consumed up to the current boundary. */
    public long lineNumber() {
        return lineNumber;
    }

    /** Byte offset of the current boundary. */
    public long endOffset() {
        return endOffset;
    }

    public long entries() { return entries; }
    public long parsed() { return parsed; }
    public long filtered() { return filtered; }
    public long skipped() { return skipped; }
    public long redacted() { return redacted; }
    public long futureDated() { return futureDated; }
    public long truncatedEntries() { return assembler.truncatedEntries(); }
    public long malformedLines() { return reader.malformedLines(); }

    public Map<String, Long> skipReasons() {
        return Map.copyOf(skipReasons);
    }
}
