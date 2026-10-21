package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.ServerNodeRepository;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.*;

@Component
public class ScheduledLogWatcher {

    private static final Logger log = LoggerFactory.getLogger(ScheduledLogWatcher.class);

    private final LogIngestionService logIngestionService;
    private final ServerNodeRepository serverNodeRepository;

    @Value("${nib.log.watcher.directory:./logs/incoming}")
    private String watchDirectoryPath;

    public ScheduledLogWatcher(LogIngestionService logIngestionService,
                               ServerNodeRepository serverNodeRepository) {
        this.logIngestionService = logIngestionService;
        this.serverNodeRepository = serverNodeRepository;
    }

    @PostConstruct
    public void init() {
        try {
            File watchDir = new File(watchDirectoryPath);
            if (!watchDir.exists()) {
                boolean created = watchDir.mkdirs();
                log.info("Initialized local log watcher directory '{}' (created: {})", watchDir.getAbsolutePath(), created);
            }
            File processedDir = new File(watchDir, "processed");
            if (!processedDir.exists()) {
                processedDir.mkdirs();
            }

            // Canonical incoming watch directory and its dedicated processed archive
            File canonicalIncoming = new File("C:\\Users\\selam\\Desktop\\NiBmOnitor\\backend\\data\\logs\\watch\\incoming");
            if (!canonicalIncoming.exists()) {
                boolean created = canonicalIncoming.mkdirs();
                log.info("Created canonical watch incoming directory '{}' (created: {})", canonicalIncoming.getAbsolutePath(), created);
            }
            File canonicalProcessed = new File(canonicalIncoming, "processed");
            if (!canonicalProcessed.exists()) {
                canonicalProcessed.mkdirs();
            }
        } catch (Exception e) {
            log.warn("Could not pre-create watch directory: {}", e.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${nib.log.watcher.interval-ms:3000}", initialDelay = 3000)
    public void scanAndIngestLogs() {
        // Collect list of canonical directories to scan
        Set<File> directoriesToScan = new LinkedHashSet<>();
        directoriesToScan.add(new File("C:\\Users\\selam\\Desktop\\NiBmOnitor\\backend\\data\\logs\\watch\\incoming"));

        File configuredDir = new File(watchDirectoryPath);
        if (configuredDir.exists() && !configuredDir.getAbsolutePath().equalsIgnoreCase("C:\\Users\\selam\\Desktop\\NiBmOnitor\\backend\\data\\logs\\watch\\incoming")) {
            directoriesToScan.add(configuredDir);
        }

        File windowsDir = new File("C:/nib_logs/incoming");
        if (windowsDir.exists()) {
            directoriesToScan.add(windowsDir);
        }

        for (File dir : directoriesToScan) {
            if (dir.exists() && dir.isDirectory()) {
                scanDirectory(dir);
            }
        }
    }

    private void scanDirectory(File watchDir) {
        File processedDir = new File(watchDir, "processed");
        if (!processedDir.exists()) {
            processedDir.mkdirs();
        }

        // 1. Check for server subdirectories (e.g. ./logs/incoming/nib-superapp-srv01/)
        // Exclude 'processed' and 'incoming'
        File[] serverFolders = watchDir.listFiles(f -> f.isDirectory() && 
            !f.getName().equalsIgnoreCase("processed") && 
            !f.getName().equalsIgnoreCase("incoming"));
        if (serverFolders != null) {
            for (File sDir : serverFolders) {
                String serverName = sDir.getName();
                Optional<ServerNode> nodeOpt = serverNodeRepository.findByName(serverName);
                String format = nodeOpt.map(ServerNode::getLogFormat).orElse("STANDARD");

                File[] logFiles = sDir.listFiles((d, name) -> isLogFile(name));
                if (logFiles != null) {
                    for (File file : logFiles) {
                        processFile(file, format, serverName, processedDir);
                    }
                }
            }
        }

        // 2. Check for flat files dropped directly into watch folder
        File[] flatFiles = watchDir.listFiles((d, name) -> isLogFile(name) && !name.equalsIgnoreCase("processed"));
        if (flatFiles != null) {
            for (File file : flatFiles) {
                String detectedServer = detectServerFromName(file.getName());
                Optional<ServerNode> nodeOpt = serverNodeRepository.findByName(detectedServer);
                String format = nodeOpt.map(ServerNode::getLogFormat).orElse("STANDARD");

                processFile(file, format, detectedServer, processedDir);
            }
        }
    }

    private boolean isLogFile(String name) {
        String lower = name.toLowerCase();
        return lower.endsWith(".log") || lower.endsWith(".txt") || lower.endsWith(".csv");
    }

    private void processFile(File file, String format, String serverName, File processedDir) {
        if (!file.canRead() || file.length() == 0) {
            return;
        }

        try {
            log.info("Scheduled Directory Watcher: Ingesting file '{}' for server '{}'", file.getAbsolutePath(), serverName);
            int count = logIngestionService.ingestFile(file, format, serverName, true);
            log.info("Scheduled Directory Watcher: Ingested {} lines from '{}'", count, file.getName());

            // Move file to processed directory with timestamp prefix
            String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss_").format(new Date());
            Path targetPath = processedDir.toPath().resolve(timestamp + file.getName());
            Files.move(file.toPath(), targetPath, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.error("Failed to move processed log file '{}'", file.getAbsolutePath(), e);
        } catch (Exception e) {
            log.error("Error processing watched file '{}'", file.getAbsolutePath(), e);
        }
    }

    private String detectServerFromName(String filename) {
        String lower = filename.toLowerCase();
        if (lower.contains("superapp")) return "nib-superapp-srv01";
        if (lower.contains("wso2") || lower.contains("esb")) return "nib-wso2-esb01";
        if (lower.contains("t24") || lower.contains("core")) return "nib-t24-core01";
        if (lower.contains("ethswitch") || lower.contains("ips") || lower.contains("gw")) return "nib-ethswitch-gw01";
        return "nib-superapp-srv01"; // Fallback default server
    }
}
