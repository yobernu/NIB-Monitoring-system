package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.ingestion.ChunkProgress;
import com.nibbank.monitor.service.ingestion.IngestionChunkWriter;
import com.nibbank.monitor.service.ingestion.PreparedLine;
import com.nibbank.monitor.service.parser.LogParserRegistry;
import com.nibbank.monitor.service.parser.ParsedLogResult;
import com.nibbank.monitor.util.LogSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Log ingestion pipeline (FR-1, NFR-2.1).
 * <p>
 * Lines are sanitised, noise-filtered and parsed outside any transaction, then written in chunks of
 * {@code nib.ingestion.chunk-size} lines, one transaction per chunk ({@link IngestionChunkWriter}). Tracked
 * jobs record their resume point in the same transaction, so a restarted job continues exactly after the
 * last committed chunk.
 * <p>
 * Failure handling: transient database errors (lock waits, deadlocks, two writers creating the same
 * transaction trace) retry the chunk; a chunk that still fails is written line by line so that one bad
 * line is skipped instead of the whole batch (NFR-3.3).
 */
@Service
public class LogIngestionService {

    private static final Logger log = LoggerFactory.getLogger(LogIngestionService.class);
    /**
     * Structural SQL detection (upper-cased input):
     * SELECT followed by a column list token (quoted/bracketed/qualified identifier, *, TOP/DISTINCT, aggregate),
     * INSERT INTO table (cols|VALUES|SELECT), UPDATE table SET, DELETE FROM table.
     */
    static final java.util.regex.Pattern SQL_STATEMENT = java.util.regex.Pattern.compile(
        "\\bSELECT\\s*(?:TOP\\s*\\(?\\d+\\)?\\s*|DISTINCT\\s+)?(?:[\"\\[*`]|[A-Z_][A-Z0-9_]*\\.[A-Z_\"\\[`*]|(?:COUNT|SUM|MAX|MIN|AVG|CAST|COALESCE)\\s*\\()"
        + "|\\bINSERT\\s+INTO\\s+[\"\\[`]?[A-Z0-9_.]+[\"\\]`]?\\s*(?:\\(|VALUES\\b|SELECT\\b)"
        + "|\\bUPDATE\\s+[\"\\[`]?[A-Z0-9_.]+[\"\\]`]?(?:\\s+AS\\s+[\"\\[`]?\\w+[\"\\]`]?)?\\s+SET\\b"
        + "|\\bDELETE\\s+FROM\\s+[\"\\[`]?[A-Z0-9_.]+[\"\\]`]?(?:\\s+WHERE\\b|\\s*;|\\s*$)");

    /** Control characters other than TAB; stripped to keep stored log text printable and log-injection safe. */
    private static final java.util.regex.Pattern CONTROL_CHARS = java.util.regex.Pattern.compile("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]");

    private static final int MAX_ATTEMPTS = 3;

    private final LogParserRegistry parserRegistry;
    private final IngestionChunkWriter chunkWriter;
    private final ServerNodeRepository serverNodeRepository;
    private final int chunkSize;

    public LogIngestionService(LogParserRegistry parserRegistry,
                               IngestionChunkWriter chunkWriter,
                               ServerNodeRepository serverNodeRepository,
                               @Value("${nib.ingestion.chunk-size:500}") int chunkSize) {
        this.parserRegistry = parserRegistry;
        this.chunkWriter = chunkWriter;
        this.serverNodeRepository = serverNodeRepository;
        this.chunkSize = Math.max(1, chunkSize);
    }

    /** Outcome counters of a streamed ingestion; positions are absolute within the source. */
    public record Result(long linesRead, long processedBytes, long ingested, long filtered, long skipped) {
    }

    /** Thrown between chunks when the worker thread is interrupted (shutdown); the job stays resumable. */
    public static class IngestionInterruptedException extends RuntimeException {
        public IngestionInterruptedException() {
            super("Ingestion interrupted");
        }
    }

    public static boolean isInfrastructureNoise(String logLine) {
        if (logLine == null || logLine.isBlank()) {
            return false;
        }

        String upperLine = logLine.toUpperCase(java.util.Locale.ROOT);

        // 1. ORM / data-access chatter and complete SQL statements.
        //    SQL is matched structurally (e.g. "UPDATE <table> SET", "SELECT <col-list> ... FROM") so that business
        //    messages merely containing words like "update" or "select" are NOT discarded.
        if (upperLine.contains("MICROSOFT.ENTITYFRAMEWORKCORE") ||
            upperLine.contains("EXECUTED DBCOMMAND") ||
            upperLine.contains("EXECUTING DBCOMMAND") ||
            upperLine.contains("COMMANDTYPE") ||
            upperLine.contains("CONNECTION OPENED") ||
            upperLine.contains("CONNECTION CLOSED") ||
            SQL_STATEMENT.matcher(upperLine).find()) {
            return true;
        }

        // 2. LINQ Lambda & Variable Bindings (case-insensitive)
        if (upperLine.contains("WHERE(T =>") ||
            upperLine.contains("WHERE(X =>") ||
            upperLine.contains("WHERE(A =>") ||
            upperLine.contains("WHERE(U =>") ||
            upperLine.contains("__PHONE_") ||
            upperLine.contains("__P_") ||
            upperLine.contains("LINQTODB") ||
            upperLine.contains("EXPRESSIONTREE") ||
            upperLine.contains("=> T.") ||
            upperLine.contains("=> X.") ||
            upperLine.contains("=> A.") ||
            upperLine.contains("=> U.")) {
            return true;
        }

        // 3. EF Core Internals, Expression Trees & Compiler Traces (case-insensitive)
        if (upperLine.contains("PARENTIDENTIFIERVALUECOMPARERS") ||
            upperLine.contains("LIFTABLE CONSTANT:") ||
            upperLine.contains("EXPRESSION<") ||
            upperLine.contains("LAMBDAEXPRESSION") ||
            upperLine.contains("PARAMETEREXPRESSION") ||
            upperLine.contains("CONSTANTEXPRESSION") ||
            upperLine.contains("METHODCALLEXPRESSION") ||
            upperLine.contains("MEMBEREXPRESSION") ||
            upperLine.contains("BINARYEXPRESSION") ||
            upperLine.contains("UNARYEXPRESSION") ||
            upperLine.contains("QUERYCOMPILATIONCONTEXT") ||
            upperLine.contains("RELATIONALQUERYABLEMETHODTRANSLATINGEXPRESSIONVISITOR") ||
            upperLine.contains("SHAPEDQUERYCOMPILINGEXPRESSIONVISITOR") ||
            upperLine.contains("VALUEBUFFER") ||
            upperLine.contains("K__BACKINGFIELD") ||
            upperLine.contains("INSTANCE.<") ||
            upperLine.contains("COMPILING QUERY")) {
            return true;
        }

        // 4. Raw .NET Stack Traces and Framework Namespaces (case-insensitive)
        if (upperLine.contains("AT SYSTEM.") ||
            upperLine.contains("AT MICROSOFT.") ||
            upperLine.contains("--- END OF STACK TRACE") ||
            upperLine.contains("AT LAMBDA_") ||
            upperLine.contains("SYSTEM.NET.HTTP") ||
            upperLine.contains("SYSTEM.IO") ||
            upperLine.contains("SYSTEM.DATA") ||
            upperLine.contains("MICROSOFT.EXTENSIONS")) {
            return true;
        }

        // 5. Additional database connection, command, and ORM lifecycle patterns
        if (upperLine.contains("DBCOMMAND") ||
            upperLine.contains("COMMANDTIMEOUT") ||
            upperLine.contains("DBCONNECTION") ||
            upperLine.contains("OPENING CONNECTION") ||
            upperLine.contains("OPENED CONNECTION") ||
            upperLine.contains("CLOSING CONNECTION") ||
            upperLine.contains("CLOSED CONNECTION") ||
            upperLine.contains("ORACLERELATIONALCOMMAND") ||
            upperLine.contains("ORACLEEXECUTIONSTRATEGY") ||
            upperLine.contains("MICROSOFT.ASPNETCORE") ||
            upperLine.contains("FETCH FIRST")) {
            return true;
        }

        // 6. Multi-line SQL clauses, stack frames and query fragments
        String trimmed = upperLine.trim();
        if (trimmed.startsWith("AT SYSTEM.") ||
            trimmed.startsWith("AT MICROSOFT.") ||
            trimmed.startsWith("--- END OF STACK TRACE") ||
            trimmed.startsWith("--- END OF INNER EXCEPTION") ||
            trimmed.startsWith("AT LAMBDA_") ||
            trimmed.startsWith("SYSTEM.NET.HTTP") ||
            trimmed.startsWith("SYSTEM.IO") ||
            trimmed.startsWith("SYSTEM.DATA") ||
            trimmed.startsWith("MICROSOFT.EXTENSIONS") ||
            (trimmed.startsWith("AT ") && (trimmed.contains("(") || trimmed.contains(".")))) {
            return true;
        }
        if (trimmed.startsWith("FROM ") ||
            trimmed.startsWith("FROM\"") ||
            trimmed.startsWith("FROM(") ||
            trimmed.startsWith("WHERE ") ||
            trimmed.startsWith("WHERE\"") ||
            trimmed.startsWith("WHERE(") ||
            trimmed.startsWith("LEFT JOIN") ||
            trimmed.startsWith("INNER JOIN") ||
            trimmed.startsWith("RIGHT JOIN") ||
            trimmed.startsWith("CROSS JOIN") ||
            trimmed.startsWith("JOIN ") ||
            trimmed.startsWith("ORDER BY") ||
            trimmed.startsWith("GROUP BY") ||
            trimmed.startsWith("HAVING ") ||
            trimmed.startsWith(") \"") ||
            trimmed.startsWith(")\"") ||
            trimmed.startsWith("),") ||
            trimmed.startsWith("AND ") ||
            trimmed.startsWith("OR ") ||
            trimmed.startsWith("SET ") ||
            trimmed.startsWith("VALUES ") ||
            trimmed.startsWith("VALUES(") ||
            trimmed.startsWith("SELECT ") ||
            trimmed.startsWith("SELECT\"") ||
            trimmed.startsWith("DECLARE") ||
            trimmed.startsWith("BEGIN") ||
            trimmed.startsWith("END;") ||
            trimmed.contains("SQL%ROWCOUNT") ||
            trimmed.contains("V_ROWCOUNT") ||
            trimmed.startsWith("RETURNING ") ||
            trimmed.startsWith("TYPE \"")) {
            return true;
        }

        // 4. Standalone SQL fragments (quoted column projections and parentheses)
        if (trimmed.startsWith("\"") && (trimmed.contains("\".\"") || trimmed.endsWith("\","))) {
            return true;
        }
        if (trimmed.equals(")") || trimmed.equals(");") || trimmed.equals("(") || trimmed.equals("),")) {
            return true;
        }

        return false;
    }

    /** Removes a UTF-8 byte-order mark and non-printable control characters from a raw line. */
    static String sanitizeLine(String line) {
        if (line == null) {
            return null;
        }
        String cleaned = line.startsWith("\uFEFF") ? line.substring(1) : line;
        return CONTROL_CHARS.matcher(cleaned).replaceAll("");
    }

    /** Ingests one line in its own transaction (live simulation, tests). Returns null for blank/noise/unparseable lines. */
    public LogEntry ingestLogLine(String rawLine, String serverFormat, String serverNameFallback, boolean isOnline) {
        String logLine = sanitizeLine(rawLine);
        if (logLine == null || logLine.isBlank() || isInfrastructureNoise(logLine)) {
            return null;
        }
        PreparedLine prepared = parse(logLine, serverFormat, serverNameFallback, 1, 0);
        if (prepared == null) {
            return null;
        }
        List<LogEntry> saved = writeWithRetry(List.of(prepared), isOnline, ChunkProgress.untracked());
        return saved.isEmpty() ? null : saved.get(0);
    }

    /**
     * Streams {@code reader} in chunks.
     *
     * @param jobId       job whose progress is committed with every chunk, or null (untracked)
     * @param resumeLines lines already committed by an earlier run of the same job (skipped here)
     * @param resumeBytes bytes corresponding to {@code resumeLines}
     */
    public Result ingest(BufferedReader reader, String serverFormat, String serverName, boolean isOnline,
                         Long jobId, long resumeLines, long resumeBytes) throws IOException {
        long lineNo = 0;
        String line;
        while (lineNo < resumeLines && reader.readLine() != null) {
            lineNo++;
        }
        long bytes = resumeBytes;
        long committedLine = lineNo;
        long ingested = 0;
        long filtered = 0;
        long skipped = 0;
        long pendingFiltered = 0;
        long pendingSkipped = 0;
        List<PreparedLine> buffer = new ArrayList<>(chunkSize);

        while ((line = reader.readLine()) != null) {
            lineNo++;
            bytes += utf8Length(line) + 1;
            String clean = sanitizeLine(line);
            if (clean == null || clean.isBlank()) {
                // blank lines are neither stored nor counted
            } else if (isInfrastructureNoise(clean)) {
                pendingFiltered++;
            } else {
                PreparedLine prepared = parse(clean, serverFormat, serverName, lineNo, bytes);
                if (prepared == null) {
                    pendingSkipped++;
                } else {
                    buffer.add(prepared);
                }
            }
            // Flush full chunks; also bound the uncommitted span when a file is mostly noise
            if (buffer.size() >= chunkSize || lineNo - committedLine >= 20L * chunkSize) {
                long[] r = flush(buffer, isOnline, jobId, lineNo, bytes, pendingFiltered, pendingSkipped);
                ingested += r[0];
                filtered += r[1];
                skipped += r[2];
                buffer.clear();
                pendingFiltered = 0;
                pendingSkipped = 0;
                committedLine = lineNo;
                if (Thread.currentThread().isInterrupted()) {
                    throw new IngestionInterruptedException();
                }
            }
        }
        if (!buffer.isEmpty() || lineNo > committedLine) {
            long[] r = flush(buffer, isOnline, jobId, lineNo, bytes, pendingFiltered, pendingSkipped);
            ingested += r[0];
            filtered += r[1];
            skipped += r[2];
        }
        return new Result(lineNo, bytes, ingested, filtered, skipped);
    }

    /** Untracked ingestion of a local file (development sample data). Returns the number of stored lines. */
    public int ingestFile(File file, String serverFormat, String serverName, boolean isOnline) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            return (int) ingest(reader, serverFormat, serverName, isOnline, null, 0, 0).ingested();
        } catch (IOException e) {
            log.error("Failed to ingest file: {}", LogSanitizer.clean(file.getAbsolutePath()), e);
            return 0;
        }
    }

    /** Development sample data: per-server sub-folders (format from the registered node) or a flat folder. */
    public int ingestDirectory(File directory, boolean isOnline) {
        if (!directory.exists() || !directory.isDirectory()) {
            return 0;
        }
        int count = 0;
        File[] serverDirs = directory.listFiles(f -> f.isDirectory() && !f.getName().equalsIgnoreCase("watch") && !f.getName().equalsIgnoreCase("processed"));
        if (serverDirs != null && serverDirs.length > 0) {
            for (File sDir : serverDirs) {
                String serverName = sDir.getName();
                Optional<ServerNode> nodeOpt = serverNodeRepository.findByName(serverName);
                String format = nodeOpt.map(ServerNode::getLogFormat).orElse("STANDARD");
                File[] logFiles = sDir.listFiles((dir, name) -> name.endsWith(".log") || name.endsWith(".txt"));
                if (logFiles != null) {
                    for (File logFile : logFiles) {
                        count += ingestFile(logFile, format, serverName, isOnline);
                    }
                }
            }
        } else {
            File[] files = directory.listFiles((dir, name) -> name.endsWith(".log") || name.endsWith(".txt"));
            if (files != null) {
                for (File file : files) {
                    count += ingestFile(file, "STANDARD", "nib-superapp-srv01", isOnline);
                }
            }
        }
        log.info("Completed directory ingestion: {} logs processed.", count);
        return count;
    }

    // ------------------------------------------------------------------ internals

    private PreparedLine parse(String logLine, String serverFormat, String serverNameFallback, long lineNo, long byteOffset) {
        try {
            ParsedLogResult parsed = parserRegistry.parseLogLine(logLine, serverFormat, serverNameFallback);
            if (parsed == null) {
                log.debug("Unparseable log line skipped: {}", LogSanitizer.clean(logLine));
                return null;
            }
            return new PreparedLine(parsed, logLine, serverNameFallback, LocalDateTime.now(), lineNo, byteOffset);
        } catch (RuntimeException ex) {
            log.warn("Skipping line {} that could not be parsed: {}", lineNo, LogSanitizer.clean(ex.getMessage()));
            return null;
        }
    }

    /** @return {ingested, filtered, skipped} actually recorded */
    private long[] flush(List<PreparedLine> buffer, boolean isOnline, Long jobId, long lineNo, long bytes,
                         long filtered, long skipped) {
        try {
            writeWithRetry(buffer, isOnline, new ChunkProgress(jobId, lineNo, bytes, buffer.size(), filtered, skipped));
            return new long[] {buffer.size(), filtered, skipped};
        } catch (RuntimeException chunkFailure) {
            if (buffer.isEmpty()) {
                throw chunkFailure; // nothing to isolate: the database itself is failing
            }
            log.warn("Chunk ending at line {} could not be written ({}); retrying line by line",
                lineNo, LogSanitizer.clean(rootMessage(chunkFailure)));
        }
        long ok = 0;
        long failed = 0;
        for (int i = 0; i < buffer.size(); i++) {
            PreparedLine p = buffer.get(i);
            boolean last = i == buffer.size() - 1;
            // Each line commits its own position; the last one also covers trailing filtered/skipped lines
            long position = last ? lineNo : p.lineNumber();
            long offset = last ? bytes : p.byteOffset();
            long addFiltered = last ? filtered : 0;
            long addSkipped = last ? skipped : 0;
            try {
                writeWithRetry(List.of(p), isOnline, new ChunkProgress(jobId, position, offset, 1, addFiltered, addSkipped));
                ok++;
            } catch (RuntimeException lineFailure) {
                failed++;
                log.warn("Skipping line {}: {}", p.lineNumber(), LogSanitizer.clean(rootMessage(lineFailure)));
                writeWithRetry(List.of(), isOnline, new ChunkProgress(jobId, position, offset, 0, addFiltered, addSkipped + 1));
            }
        }
        return new long[] {ok, filtered, skipped + failed};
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

    private static int utf8Length(String s) {
        int bytes = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x80) {
                bytes++;
            } else if (c < 0x800) {
                bytes += 2;
            } else if (Character.isHighSurrogate(c)) {
                bytes += 4;
                i++;
            } else {
                bytes += 3;
            }
        }
        return bytes;
    }
}
