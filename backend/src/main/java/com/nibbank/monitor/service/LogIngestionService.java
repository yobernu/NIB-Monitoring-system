package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.*;
import com.nibbank.monitor.repository.AlertEventRepository;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.parser.LogParserRegistry;
import com.nibbank.monitor.service.parser.ParsedLogResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Optional;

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

    private final LogParserRegistry parserRegistry;
    private final LogEntryRepository logEntryRepository;
    private final ServerNodeRepository serverNodeRepository;
    private final TransactionCorrelationService correlationService;
    private final AlertEventRepository alertEventRepository;

    @Value("${nib.log.ingestion.directory:./data/logs}")
    private String logDirectoryPath;

    public LogIngestionService(LogParserRegistry parserRegistry,
                               LogEntryRepository logEntryRepository,
                               ServerNodeRepository serverNodeRepository,
                               TransactionCorrelationService correlationService,
                               AlertEventRepository alertEventRepository) {
        this.parserRegistry = parserRegistry;
        this.logEntryRepository = logEntryRepository;
        this.serverNodeRepository = serverNodeRepository;
        this.correlationService = correlationService;
        this.alertEventRepository = alertEventRepository;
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

    public LogEntry ingestLogLine(String rawLine, String serverFormat, String serverNameFallback, boolean isOnline) {
        String logLine = sanitizeLine(rawLine);
        if (logLine == null || logLine.isBlank()) {
            return null;
        }

        // Filter infrastructure noise outside transaction to avoid overhead
        if (isInfrastructureNoise(logLine)) {
            return null;
        }

        return doIngestLogLine(logLine, serverFormat, serverNameFallback, isOnline);
    }

    @Transactional
    private LogEntry doIngestLogLine(String logLine, String serverFormat, String serverNameFallback, boolean isOnline) {
        ParsedLogResult parsed = parserRegistry.parseLogLine(logLine, serverFormat, serverNameFallback);
        if (parsed == null) {
            log.debug("Unparseable log line skipped: {}", com.nibbank.monitor.util.LogSanitizer.clean(logLine));
            return null;
        }

        LogEntry entry = new LogEntry();
        // Explicitly set ID to null so Hibernate relies on database IDENTITY auto-increment
        entry.setId(null);
        entry.setTimestamp(parsed.getTimestamp() != null ? parsed.getTimestamp() : LocalDateTime.now());
        entry.setLogLevel(parsed.getLogLevel() != null ? parsed.getLogLevel() : LogLevel.INFO);
        entry.setServerName(parsed.getServerName() != null ? parsed.getServerName() : serverNameFallback);
        entry.setServerIp(parsed.getServerIp());
        entry.setServiceName(parsed.getServiceName() != null ? parsed.getServiceName() : "GeneralService");
        entry.setMessage(parsed.getMessage());
        entry.setExceptionDetails(parsed.getExceptionDetails());
        entry.setRawLog(parsed.getRawLog() != null ? parsed.getRawLog() : logLine);
        entry.setTransactionId(parsed.getTransactionId());
        entry.setPhoneNumber(parsed.getPhoneNumber());
        entry.setAccountNumber(parsed.getAccountNumber());
        entry.setCreditorAccount(parsed.getCreditorAccount());
        entry.setDebtorName(parsed.getDebtorName());
        entry.setCreditorName(parsed.getCreditorName());
        entry.setSenderBank(parsed.getSenderBank());
        entry.setReceiverBank(parsed.getReceiverBank());
        entry.setIpsMessageId(parsed.getIpsMessageId());
        entry.setExecutionStatus(parsed.getExecutionStatus());
        entry.setRemarks(parsed.getRemarks());
        entry.setAmount(parsed.getAmount());
        entry.setCurrency(parsed.getCurrency());
        entry.setChannel(parsed.getChannel());
        entry.setResponseCode(parsed.getResponseCode());
        entry.setHopSequence(parsed.getHopSequence());
        entry.setIsOnline(isOnline);

        // Save and flush log entry to guarantee primary key assignment by database sequence/auto-increment
        LogEntry savedEntry = logEntryRepository.saveAndFlush(entry);

        // Update Server Node Statistics
        updateServerMetrics(savedEntry.getServerName(), savedEntry.getLogLevel());

        // Perform Multi-Hop Transaction Correlation if transaction ID is present
        if (savedEntry.getTransactionId() != null && !savedEntry.getTransactionId().isBlank()) {
            try {
                correlationService.correlate(savedEntry);
            } catch (Exception ex) {
                log.warn("Non-fatal: could not correlate transaction {}: {}", savedEntry.getTransactionId(), ex.getMessage());
            }
        }

        // Trigger Alert if Critical or Error
        if (savedEntry.getLogLevel() == LogLevel.CRITICAL || savedEntry.getLogLevel() == LogLevel.ERROR) {
            try {
                triggerAlertForLog(savedEntry);
            } catch (Exception ex) {
                log.warn("Non-fatal: could not trigger alert for log entry {}: {}", savedEntry.getId(), ex.getMessage());
            }
        }

        return savedEntry;
    }

    private void updateServerMetrics(String serverName, LogLevel level) {
        if (serverName == null) return;
        Optional<ServerNode> nodeOpt = serverNodeRepository.findByName(serverName);
        if (nodeOpt.isPresent()) {
            ServerNode node = nodeOpt.get();
            node.setTotalLogCount((node.getTotalLogCount() == null ? 0 : node.getTotalLogCount()) + 1);
            if (level == LogLevel.ERROR || level == LogLevel.CRITICAL) {
                node.setErrorLogCount((node.getErrorLogCount() == null ? 0 : node.getErrorLogCount()) + 1);
                node.setStatus(level == LogLevel.CRITICAL ? "DEGRADED" : node.getStatus());
            }
            node.setLastHeartbeat(LocalDateTime.now());
            serverNodeRepository.save(node);
        }
    }

    private void triggerAlertForLog(LogEntry logEntry) {
        AlertSeverity severity = logEntry.getLogLevel() == LogLevel.CRITICAL ? AlertSeverity.CRITICAL : AlertSeverity.HIGH;
        String title = String.format("[%s Alert] %s on %s", severity, logEntry.getServiceName(), logEntry.getServerName());
        String desc = logEntry.getMessage();
        if (logEntry.getExceptionDetails() != null) {
            desc += "\nException: " + logEntry.getExceptionDetails();
        }
        // Alerts are e-mailed and shown to every operator: never persist customer PII in them
        desc = com.nibbank.monitor.util.PiiMasker.maskText(desc);

        AlertEvent alert = new AlertEvent(title, desc, severity, logEntry.getServerName(),
            logEntry.getServiceName(), logEntry.getTransactionId(), logEntry.getId());
        alert.setId(null);

        alertEventRepository.saveAndFlush(alert);
    }

    @Transactional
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
            // Flat directory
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

    public int ingestFile(File file, String serverFormat, String serverName, boolean isOnline) {
        int count = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isBlank()) {
                    try {
                        LogEntry saved = ingestLogLine(line, serverFormat, serverName, isOnline);
                        if (saved != null) {
                            count++;
                        }
                    } catch (Exception ex) {
                        log.warn("Skipping problematic line in file '{}': {} - Reason: {}", file.getName(), line, ex.getMessage());
                    }
                }
            }
        } catch (Exception e) {
            log.error("Failed to ingest file: {}", file.getAbsolutePath(), e);
        }
        return count;
    }

    public int ingestMultipartFile(MultipartFile file, String targetServerName, boolean isOnline) {
        if (file == null || file.isEmpty()) {
            return 0;
        }

        String serverFormat = serverNodeRepository.findByName(targetServerName)
            .map(ServerNode::getLogFormat)
            .orElse("STANDARD");

        int count = 0;
        int errorCount = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isBlank()) {
                    try {
                        LogEntry saved = ingestLogLine(line, serverFormat, targetServerName, isOnline);
                        if (saved != null) {
                            count++;
                        }
                    } catch (Exception ex) {
                        errorCount++;
                        log.warn("Skipping problematic line during upload of '{}': {} - Reason: {}", 
                            com.nibbank.monitor.util.LogSanitizer.clean(file.getOriginalFilename()), com.nibbank.monitor.util.LogSanitizer.clean(line), ex.getMessage());
                    }
                }
            }
        } catch (Exception e) {
            log.error("Failed to read multipart file for server {}", targetServerName, e);
            throw new RuntimeException("Failed to read uploaded file: " + e.getMessage(), e);
        }

        log.info("Successfully ingested multipart log file '{}' for server '{}': {} entries saved ({} skipped).",
            com.nibbank.monitor.util.LogSanitizer.clean(file.getOriginalFilename()), targetServerName, count, errorCount);
        return count;
    }
}
