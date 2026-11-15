package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.ingestion.IngestionJobService;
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
 * {@code nib.log.watcher.directories}) for .log/.txt/.csv files, either flat (server detected from the
 * file name) or in per-server sub-folders.
 * <p>
 * Each stable file (unchanged for {@code nib.log.watcher.min-file-age-ms}) is:
 * <ol>
 *   <li>checksummed; a file already ingested for that node is archived as {@code DUPLICATE_*} instead;</li>
 *   <li>claimed by an atomic move into {@code processing/} and registered as an ingestion job;</li>
 *   <li>ingested with crash-safe progress, then moved to {@code processed/} (or {@code failed/}).</li>
 * </ol>
 * A file left in {@code processing/} by a crash is resumed after the last committed chunk on the next scan.
 * One application instance per watch directory.
 */
@Component
public class ScheduledLogWatcher {

    private static final Logger log = LoggerFactory.getLogger(ScheduledLogWatcher.class);
    private static final DateTimeFormatter PREFIX = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS_");
    static final String PROCESSED = "processed";
    static final String PROCESSING = "processing";
    static final String FAILED = "failed";

    private final IngestionJobService jobService;
    private final ServerNodeRepository serverNodeRepository;
    private final List<File> watchDirectories;
    private final long minFileAgeMs;

    public ScheduledLogWatcher(IngestionJobService jobService,
                               ServerNodeRepository serverNodeRepository,
                               @Value("${nib.log.watcher.directories:./data/logs/watch/incoming}") List<String> directories,
                               @Value("${nib.log.watcher.min-file-age-ms:2000}") long minFileAgeMs) {
        this.jobService = jobService;
        this.serverNodeRepository = serverNodeRepository;
        this.watchDirectories = directories.stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().map(File::new).toList();
        this.minFileAgeMs = minFileAgeMs;
    }

    @PostConstruct
    public void init() {
        for (File dir : watchDirectories) {
            File processed = new File(dir, PROCESSED);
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
        Path root = watchDir.toPath().toAbsolutePath().normalize();
        try {
            Files.createDirectories(root.resolve(PROCESSED));
            Files.createDirectories(root.resolve(PROCESSING));
            Files.createDirectories(root.resolve(FAILED));
        } catch (IOException e) {
            log.warn("Cannot prepare watch directory '{}'; skipping scan: {}", root, e.getMessage());
            return;
        }

        resumeInterruptedJobs(root);

        // 1. Per-server sub-folders, e.g. incoming/nib-superapp-srv01/*.log (only registered nodes)
        File[] serverFolders = watchDir.listFiles(f -> f.isDirectory() && !isReserved(f.getName()));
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
                        processFile(root, file.toPath(), node.get().getLogFormat(), node.get().getName());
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
                processFile(root, file.toPath(), format, detectedServer);
            }
        }
    }

    private static boolean isReserved(String name) {
        return name.equalsIgnoreCase(PROCESSED) || name.equalsIgnoreCase(PROCESSING) || name.equalsIgnoreCase(FAILED);
    }

    private static boolean isLogFile(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".log") || lower.endsWith(".txt") || lower.endsWith(".csv");
    }

    private void processFile(Path root, Path file, String format, String serverName) {
        try {
            if (!Files.isReadable(file) || Files.size(file) == 0) {
                return;
            }
            if (System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() < minFileAgeMs) {
                return; // still being written; pick it up on a later scan
            }
            String checksum = IngestionJobService.sha256(file);
            Optional<IngestionJob> existing = jobService.findBlockingDuplicate(checksum, serverName);
            if (existing.isPresent()) {
                if (existing.get().getStatus() == IngestionJob.Status.COMPLETED) {
                    log.warn("'{}' was already ingested for {} (job #{}); archived without re-ingesting",
                        LogSanitizer.clean(file.getFileName().toString()), serverName, existing.get().getId());
                    move(file, root.resolve(PROCESSED).resolve("DUPLICATE_" + stamp() + file.getFileName()));
                }
                return; // same file queued/running elsewhere (e.g. an upload): decide on a later scan
            }

            // Claim: once in processing/ no later scan can pick it up again
            Path claimed = root.resolve(PROCESSING).resolve(stamp() + file.getFileName());
            move(file, claimed);
            IngestionJob job = jobService.createWatcherJob(file.getFileName().toString(), serverName, format, checksum,
                Files.size(claimed), claimed);
            log.info("Watcher ingesting '{}' for server '{}' (job #{})", LogSanitizer.clean(file.getFileName().toString()),
                serverName, job.getId());
            complete(root, jobService.run(job.getId()), claimed);
        } catch (IOException e) {
            log.error("Watcher could not process '{}': {}", LogSanitizer.clean(file.getFileName().toString()), e.getMessage());
        } catch (RuntimeException e) {
            log.error("Error processing watched file '{}'", LogSanitizer.clean(file.getFileName().toString()), e);
        }
    }

    /** Files claimed by a run that crashed or was stopped continue after their last committed chunk. */
    private void resumeInterruptedJobs(Path root) {
        Path processing = root.resolve(PROCESSING);
        for (IngestionJob job : jobService.unfinishedWatcherJobs()) {
            Path claimed = job.getSpoolPath() == null ? null : Path.of(job.getSpoolPath()).toAbsolutePath().normalize();
            if (claimed == null || !claimed.startsWith(processing)) {
                continue; // belongs to another watch directory
            }
            log.info("Resuming watcher job #{} ('{}') after line {}", job.getId(), LogSanitizer.clean(job.getFileName()), job.getLinesRead());
            try {
                complete(root, jobService.run(job.getId()), claimed);
            } catch (IOException e) {
                log.error("Could not archive resumed file for job #{}: {}", job.getId(), e.getMessage());
            }
        }
    }

    private void complete(Path root, IngestionJob job, Path claimed) throws IOException {
        if (job == null || !Files.exists(claimed)) {
            return;
        }
        if (job.getStatus() == IngestionJob.Status.COMPLETED) {
            move(claimed, root.resolve(PROCESSED).resolve(stripStamp(claimed)));
            log.info("Watcher ingested {} lines from '{}' (job #{})", job.getIngestedCount(), LogSanitizer.clean(job.getFileName()), job.getId());
        } else if (job.getStatus() == IngestionJob.Status.FAILED) {
            move(claimed, root.resolve(FAILED).resolve(stripStamp(claimed)));
        }
        // RUNNING (interrupted by shutdown): stays in processing/ and resumes later
    }

    private static String stamp() {
        return LocalDateTime.now().format(PREFIX);
    }

    /** processing/ names already carry the claim time stamp; keep it in processed/ and failed/. */
    private static String stripStamp(Path claimed) {
        return claimed.getFileName().toString();
    }

    private static void move(Path source, Path target) throws IOException {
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
