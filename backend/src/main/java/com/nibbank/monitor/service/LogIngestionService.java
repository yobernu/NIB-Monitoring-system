package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.settings.SettingKeys;
import com.nibbank.monitor.service.ingestion.ChunkProgress;
import com.nibbank.monitor.service.ingestion.EntryStream;
import com.nibbank.monitor.service.ingestion.FormatMismatchException;
import com.nibbank.monitor.service.ingestion.IngestionChunkWriter;
import com.nibbank.monitor.service.ingestion.PreparedLine;
import com.nibbank.monitor.service.parser.LogParser;
import com.nibbank.monitor.service.parser.LogParserRegistry;
import com.nibbank.monitor.service.parser.NodeContext;
import com.nibbank.monitor.util.LogSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Log ingestion pipeline (FR-1, NFR-2.1).
 * <p>
 * The file is read as bytes and assembled into multi-line entries, redacted, parsed by the node's own parser and
 * noise-filtered outside any transaction ({@link EntryStream}); kept entries are written in chunks of
 * {@code nib.ingestion.chunk-size}, one transaction per chunk ({@link IngestionChunkWriter}). Tracked jobs record
 * their resume point — the exact byte offset after the last complete entry of the chunk — in the same
 * transaction, so a restarted job continues exactly there.
 * <p>
 * Failure handling: transient database errors (lock waits, deadlocks, two writers creating the same transaction
 * trace) retry the chunk; a chunk that still fails is written entry by entry so that one bad entry is skipped
 * instead of the whole batch (NFR-3.3).
 */
@Service
public class LogIngestionService {

    private static final Logger log = LoggerFactory.getLogger(LogIngestionService.class);
    private static final int MAX_ATTEMPTS = 3;

    private final LogParserRegistry parserRegistry;
    private final IngestionChunkWriter chunkWriter;
    private final ServerNodeRepository serverNodeRepository;
    private final Clock clock;
    /** Batch size and entry limits are read when a file starts, so a change applies to the next job. */
    private final IntSupplier chunkSize;
    private final Supplier<EntryStream.Limits> limits;

    @Autowired
    public LogIngestionService(LogParserRegistry parserRegistry,
                               IngestionChunkWriter chunkWriter,
                               ServerNodeRepository serverNodeRepository,
                               Clock clock,
                               SettingsService settings) {
        this(parserRegistry, chunkWriter, serverNodeRepository, clock,
            () -> settings.integer(SettingKeys.INGESTION_CHUNK_SIZE),
            () -> new EntryStream.Limits(settings.integer(SettingKeys.INGESTION_MAX_LINE_BYTES),
                settings.integer(SettingKeys.INGESTION_MAX_ENTRY_LINES),
                settings.integer(SettingKeys.INGESTION_MAX_ENTRY_CHARS)));
    }

    /** Default limits (tests and tools). */
    public LogIngestionService(LogParserRegistry parserRegistry, IngestionChunkWriter chunkWriter,
                               ServerNodeRepository serverNodeRepository, Clock clock, int chunkSize) {
        this(parserRegistry, chunkWriter, serverNodeRepository, clock, () -> chunkSize, EntryStream.Limits::defaults);
    }

    private LogIngestionService(LogParserRegistry parserRegistry, IngestionChunkWriter chunkWriter,
                                ServerNodeRepository serverNodeRepository, Clock clock,
                                IntSupplier chunkSize, Supplier<EntryStream.Limits> limits) {
        this.parserRegistry = parserRegistry;
        this.chunkWriter = chunkWriter;
        this.serverNodeRepository = serverNodeRepository;
        this.clock = clock;
        this.chunkSize = chunkSize;
        this.limits = limits;
    }

    /** Entries written per database transaction, as configured right now (at least one). */
    private int chunkSize() {
        return Math.max(1, chunkSize.getAsInt());
    }

    /**
     * Outcome of a streamed ingestion. {@code linesRead} / {@code processedBytes} are absolute positions in the
     * source; the counters cover this run only.
     */
    public record Result(long linesRead, long processedBytes, long ingested, long filtered, long skipped,
                         long redacted, long futureDated, Map<String, Long> skipReasons) {
    }

    /** Thrown between chunks when the worker thread is interrupted (shutdown); the job stays resumable. */
    public static class IngestionInterruptedException extends RuntimeException {
        public IngestionInterruptedException() {
            super("Ingestion interrupted");
        }
    }

    /**
     * The node lines are attributed to: the registered node's profile (zone, channel, minimum level), else an
     * unregistered context with the application zone. {@code format} overrides the node's format when given.
     */
    public NodeContext nodeContext(String serverName, String format) {
        return serverNodeRepository.findByName(serverName)
            .map(n -> NodeContext.of(n, clock.getZone()))
            .map(c -> format == null ? c : c.withFormat(format))
            .orElseGet(() -> NodeContext.unregistered(serverName, format, clock.getZone()));
    }

    /** The registered node's context (with {@code format} when given), or empty when the node does not exist. */
    public java.util.Optional<NodeContext> registeredNode(String serverName, String format) {
        if (serverName == null) {
            return java.util.Optional.empty();
        }
        return serverNodeRepository.findByName(serverName)
            .map(n -> NodeContext.of(n, clock.getZone()))
            .map(c -> format == null ? c : c.withFormat(format));
    }

    /**
     * Ingests one entry (possibly multi-line) in its own transaction — the pipeline self-test and tests.
     * Returns null when the text is filtered, skipped or not in the stated format.
     */
    public LogEntry ingestLogLine(String rawLine, String format, String serverName, boolean isOnline) {
        if (rawLine == null || rawLine.isBlank()) {
            return null;
        }
        NodeContext node = nodeContext(serverName, format);
        LogParser parser = parserRegistry.forFormat(node.logFormat()).orElse(null);
        if (parser == null) {
            return null;
        }
        List<PreparedLine> lines = new ArrayList<>(1);
        try {
            EntryStream stream = new EntryStream(new ByteArrayInputStream(rawLine.getBytes(StandardCharsets.UTF_8)),
                node, parser, clock, limits.get(), 0, 0, false);
            while (stream.advance()) {
                if (stream.current() != null) {
                    lines.add(stream.current());
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("in-memory read failed", e); // cannot happen for a byte array
        }
        if (lines.isEmpty()) {
            return null;
        }
        List<LogEntry> saved = writeWithRetry(lines, isOnline, ChunkProgress.untracked());
        return saved.isEmpty() ? null : saved.get(0);
    }

    /**
     * Streams {@code in} in chunks.
     *
     * @param in          the file from its first byte; {@code resumeBytes} are skipped here
     * @param jobId       job whose progress is committed with every chunk, or null (untracked)
     * @param resumeLines physical lines already committed by an earlier run of the same job
     * @param resumeBytes byte offset of that resume point (always an entry boundary)
     * @throws FormatMismatchException the file is not in the node's format (nothing was committed)
     */
    public Result ingest(InputStream in, NodeContext node, boolean isOnline, Long jobId, long resumeLines, long resumeBytes)
            throws IOException {
        LogParser parser = parserRegistry.forFormat(node.logFormat()).orElseThrow(() -> new FormatMismatchException(
            FormatMismatchException.UNSUPPORTED_FORMAT, "No parser exists for the log format '" + node.logFormat() + "'."));
        if (resumeBytes > 0) {
            try {
                in.skipNBytes(resumeBytes);
            } catch (EOFException e) {
                throw new IllegalStateException("the file is shorter than its committed resume point (it was changed)");
            }
        }
        EntryStream stream = new EntryStream(in, node, parser, clock, limits.get(), resumeLines, resumeBytes, true);
        int chunkSize = chunkSize();
        List<PreparedLine> buffer = new ArrayList<>(chunkSize);
        long committedLine = resumeLines;
        long committedOffset = resumeBytes;
        long ingested = 0;
        long refused = 0;

        while (stream.advance()) {
            if (stream.current() != null) {
                buffer.add(stream.current());
            }
            // Flush full chunks; also bound the uncommitted span when a file is mostly noise
            if (stream.formatConfirmed() && (buffer.size() >= chunkSize || stream.lineNumber() - committedLine >= 20L * chunkSize)) {
                long[] r = flush(buffer, isOnline, jobId, stream.lineNumber(), stream.endOffset(), stream.takePending());
                ingested += r[0];
                refused += r[1];
                buffer.clear();
                committedLine = stream.lineNumber();
                committedOffset = stream.endOffset();
                if (Thread.currentThread().isInterrupted()) {
                    throw new IngestionInterruptedException();
                }
            }
        }
        EntryStream.Pending rest = stream.takePending();
        if (!buffer.isEmpty() || stream.endOffset() > committedOffset || stream.lineNumber() > committedLine
                || rest.skipped() + rest.filtered() > 0) {
            long[] r = flush(buffer, isOnline, jobId, stream.lineNumber(), stream.endOffset(), rest);
            ingested += r[0];
            refused += r[1];
        }
        return new Result(stream.lineNumber(), stream.endOffset(), ingested, stream.filtered(), stream.skipped() + refused,
            stream.redacted(), stream.futureDated(), stream.skipReasons());
    }

    /** Untracked ingestion of a local file for a node (development sample data). Returns the stored entries. */
    public long ingestFile(File file, NodeContext node, boolean isOnline) {
        try (InputStream in = Files.newInputStream(file.toPath())) {
            return ingest(in, node, isOnline, null, 0, 0).ingested();
        } catch (IOException | FormatMismatchException e) {
            log.error("Failed to ingest sample file {}: {}", LogSanitizer.clean(file.getName()), LogSanitizer.clean(e.getMessage()));
            return 0;
        }
    }

    /**
     * Development sample data: one sub-folder per registered node (folder name = node name). Folders that are
     * not a registered node and files outside node folders are skipped — attribution is never guessed.
     */
    public long ingestDirectory(File directory, boolean isOnline) {
        File[] nodeDirs = directory.isDirectory() ? directory.listFiles(File::isDirectory) : null;
        if (nodeDirs == null) {
            return 0;
        }
        long count = 0;
        for (File dir : nodeDirs) {
            if (serverNodeRepository.findByName(dir.getName()).isEmpty()) {
                log.debug("Sample folder '{}' is not a registered node; skipped", LogSanitizer.clean(dir.getName()));
                continue;
            }
            NodeContext node = nodeContext(dir.getName(), null);
            File[] logFiles = dir.listFiles((d, name) -> name.endsWith(".log") || name.endsWith(".txt"));
            if (logFiles != null) {
                for (File logFile : logFiles) {
                    count += ingestFile(logFile, node, isOnline);
                }
            }
        }
        log.info("Completed sample directory ingestion: {} entries stored.", count);
        return count;
    }

    // ------------------------------------------------------------------ internals

    /**
     * Writes one chunk with its progress. A chunk the database refuses is retried entry by entry; an entry that
     * still fails is counted as skipped.
     *
     * @return {stored, refused by the database}
     */
    private long[] flush(List<PreparedLine> buffer, boolean isOnline, Long jobId, long lineNo, long bytes, EntryStream.Pending c) {
        try {
            writeWithRetry(buffer, isOnline, new ChunkProgress(jobId, lineNo, bytes, buffer.size(), c.filtered(), c.skipped(),
                c.redacted(), c.futureDated()));
            return new long[] {buffer.size(), 0};
        } catch (RuntimeException chunkFailure) {
            if (buffer.isEmpty()) {
                throw chunkFailure; // nothing to isolate: the database itself is failing
            }
            log.warn("Chunk ending at line {} could not be written ({}); retrying entry by entry",
                lineNo, LogSanitizer.clean(rootMessage(chunkFailure)));
        }
        long ok = 0;
        long failed = 0;
        for (int i = 0; i < buffer.size(); i++) {
            PreparedLine p = buffer.get(i);
            boolean last = i == buffer.size() - 1;
            // Each entry commits its own position; the last one also carries the chunk's other counters
            long position = last ? lineNo : p.lineNumber();
            long offset = last ? bytes : p.byteOffset();
            ChunkProgress stored = last
                ? new ChunkProgress(jobId, position, offset, 1, c.filtered(), c.skipped(), c.redacted(), c.futureDated())
                : new ChunkProgress(jobId, position, offset, 1, 0, 0, 0, 0);
            try {
                writeWithRetry(List.of(p), isOnline, stored);
                ok++;
            } catch (RuntimeException lineFailure) {
                failed++;
                log.warn("Skipping the entry ending at line {}: {}", p.lineNumber(), LogSanitizer.clean(rootMessage(lineFailure)));
                writeWithRetry(List.of(), isOnline, new ChunkProgress(jobId, position, offset, 0, stored.filtered(),
                    stored.skipped() + 1, stored.redacted(), stored.futureDated()));
            }
        }
        return new long[] {ok, failed};
    }

    private List<LogEntry> writeWithRetry(List<PreparedLine> lines, boolean isOnline, ChunkProgress progress) {
        for (int attempt = 1; ; attempt++) {
            try {
                return chunkWriter.write(lines, isOnline, progress);
            } catch (TransientDataAccessException | DataIntegrityViolationException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw e;
                }
                try {
                    Thread.sleep(25L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IngestionInterruptedException();
                }
            }
        }
    }

    private static String rootMessage(Throwable t) {
        Throwable root = t;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + ": " + root.getMessage();
    }
}
