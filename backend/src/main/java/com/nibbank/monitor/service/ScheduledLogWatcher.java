package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.util.LogSanitizer;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * FR-1.1 directory watcher. Scans the configured incoming directories (comma-separated
 * {@code nib.log.watcher.directories}, default {@code ./data/logs/watch/incoming}) for .log/.txt/.csv files,
 * either flat (server detected from the filename) or in per-server sub-folders, ingests them and moves them
 * to {@code processed/} with a timestamp prefix.
 * <p>
 * Files modified within {@code nib.log.watcher.min-file-age-ms} are skipped until the writer has finished,
 * so a file that is still being copied is never half-ingested.
 */
@Component
public class ScheduledLogWatcher {

    private static final Logger log = LoggerFactory.getLogger(ScheduledLogWatcher.class);
    private static final DateTimeFormatter PREFIX = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS_");

    private final LogIngestionService logIngestionService;
    private final ServerNodeRepository serverNodeRepository;
    private final List<File> watchDirectories;
    private final long minFileAgeMs;

    public ScheduledLogWatcher(LogIngestionService logIngestionService,
                               ServerNodeRepository serverNodeRepository,
                               @Value("${nib.log.watcher.directories:./data/logs/watch/incoming}") List<String> directories,
                               @Value("${nib.log.watcher.min-file-age-ms:2000}") long minFileAgeMs) {
        this.logIngestionService = logIngestionService;
        this.serverNodeRepository = serverNodeRepository;
        this.watchDirectories = directories.stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().map(File::new).toList();
        this.minFileAgeMs = minFileAgeMs;
    }

    @PostConstruct
    public void init() {
        for (File dir : watchDirectories) {
            File processed = new File(dir, "processed");
            if (!processed.exists() && !processed.mkdirs()) {
                log.warn("Could not create watch directory '{}'", processed.getAbsolutePath());
            } else {
                log.info("Log watcher monitoring '{}'", dir.getAbsolutePath());
            }
        }
    }

    @Scheduled(fixedDelayString = "${nib.log.watcher.interval-ms:3000}", initialDelay = 3000)
    public void scanAndIngestLogs() {
        for (File dir : watchDirectories) {
            if (dir.isDirectory()) {
                scanDirectory(dir);
            }
        }
    }

    void scanDirectory(File watchDir) {
        File processedDir = new File(watchDir, "processed");
        if (!processedDir.exists() && !processedDir.mkdirs()) {
            log.warn("Cannot create processed directory '{}'; skipping scan", processedDir.getAbsolutePath());
            return;
        }

        // 1. Per-server sub-folders, e.g. incoming/nib-superapp-srv01/*.log (only registered nodes)
        File[] serverFolders = watchDir.listFiles(f -> f.isDirectory() && !f.getName().equalsIgnoreCase("processed"));
        if (serverFolders != null) {
            for (File sDir : serverFolders) {
                Optional<ServerNode> node = serverNodeRepository.findByName(sDir.getName());
                if (node.isEmpty()) {
                    log.warn("Ignoring watch sub-folder '{}': not a registered server node", LogSanitizer.clean(sDir.getName()));
                    continue;
                }
                File[] logFiles = sDir.listFiles(f -> f.isFile() && isLogFile(f.getName()));
                if (logFiles != null) {
                    for (File file : logFiles) {
                        processFile(file, node.get().getLogFormat(), node.get().getName(), processedDir);
                    }
                }
            }
        }

        // 2. Flat files dropped directly into the watch folder
        File[] flatFiles = watchDir.listFiles(f -> f.isFile() && isLogFile(f.getName()));
        if (flatFiles != null) {
            for (File file : flatFiles) {
                String detectedServer = detectServerFromName(file.getName());
                String format = serverNodeRepository.findByName(detectedServer).map(ServerNode::getLogFormat).orElse("STANDARD");
                processFile(file, format, detectedServer, processedDir);
            }
        }
    }

    private static boolean isLogFile(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".log") || lower.endsWith(".txt") || lower.endsWith(".csv");
    }

    private void processFile(File file, String format, String serverName, File processedDir) {
        if (!file.canRead() || file.length() == 0) {
            return;
        }
        if (System.currentTimeMillis() - file.lastModified() < minFileAgeMs) {
            return; // still being written; pick it up on a later scan
        }
        try {
            log.info("Watcher ingesting '{}' for server '{}'", LogSanitizer.clean(file.getName()), serverName);
            int count = logIngestionService.ingestFile(file, format, serverName, true);
            log.info("Watcher ingested {} lines from '{}'", count, LogSanitizer.clean(file.getName()));
            moveToProcessed(file.toPath(), processedDir.toPath());
        } catch (IOException e) {
            log.error("Failed to archive processed log file '{}'", LogSanitizer.clean(file.getName()), e);
        } catch (Exception e) {
            log.error("Error processing watched file '{}'", LogSanitizer.clean(file.getName()), e);
        }
    }

    private static void moveToProcessed(Path source, Path processedDir) throws IOException {
        Path target = processedDir.resolve(LocalDateTime.now().format(PREFIX) + source.getFileName());
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static String detectServerFromName(String filename) {
        String lower = filename.toLowerCase(Locale.ROOT);
        if (lower.contains("superapp")) return "nib-superapp-srv01";
        if (lower.contains("wso2") || lower.contains("esb")) return "nib-wso2-esb01";
        if (lower.contains("t24") || lower.contains("core")) return "nib-t24-core01";
        if (lower.contains("ethswitch") || lower.contains("ips") || lower.contains("gw")) return "nib-ethswitch-gw01";
        return "nib-superapp-srv01";
    }
}
