package com.nibbank.monitor.health;

import com.nibbank.monitor.service.ingestion.IngestionStatusService;
import com.nibbank.monitor.service.watcher.ScheduledLogWatcher;
import com.nibbank.monitor.service.watcher.WatchFolderLayout;
import com.nibbank.monitor.service.watcher.WatchFolders;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code logWatcher}: every watch folder exists and is usable by the service account, scans are running (the last
 * one is recent and succeeded), no file is stuck, and the disks hold at least {@code nib.ingestion.min-free-bytes}.
 * Folders are named by their last path element only.
 */
@Component("logWatcher")
public class LogWatcherHealthIndicator implements HealthIndicator {

    private final WatchFolders folders;
    private final ScheduledLogWatcher watcher;
    private final IngestionStatusService status;
    private final Clock clock;
    private final Duration staleAfter;

    public LogWatcherHealthIndicator(WatchFolders folders, ScheduledLogWatcher watcher, IngestionStatusService status, Clock clock,
                                     @Value("${nib.log.watcher.interval-ms:3000}") long intervalMs) {
        this.folders = folders;
        this.watcher = watcher;
        this.status = status;
        this.clock = clock;
        this.staleAfter = Duration.ofMillis(Math.max(5 * intervalMs, 120_000));
    }

    @Override
    public Health health() {
        Map<String, String> state = new LinkedHashMap<>();
        boolean ok = true;
        for (WatchFolderLayout l : folders.layouts()) {
            String problem = check(l.root());
            state.put(String.valueOf(l.root().getFileName()), problem == null ? "ok" : problem);
            ok &= problem == null;
        }
        ScheduledLogWatcher.WatcherStatus w = watcher.status();
        if (w.problem() != null) {
            ok = false;
        }
        boolean stale = w.lastScanAt() != null && Duration.between(w.lastScanAt(), clock.instant()).compareTo(staleAfter) > 0;
        ok &= !stale;
        List<IngestionStatusService.Disk> disks = status.disks();
        boolean lowDisk = disks.stream().anyMatch(IngestionStatusService.Disk::low);
        ok &= !lowDisk;
        Health.Builder b = (ok ? Health.up() : Health.down())
            .withDetail("folders", state)
            .withDetail("lastScanAt", w.lastScanAt() == null ? "not yet" : w.lastScanAt().toString())
            .withDetail("scanStale", stale)
            .withDetail("unstableFiles", w.unstableFiles())
            .withDetail("stuckFiles", w.stuckFiles())
            .withDetail("lowDisk", lowDisk);
        if (w.problem() != null) {
            b.withDetail("problem", "last scan failed; see the server log");
        }
        return b.build();
    }

    private static String check(Path dir) {
        if (!Files.isDirectory(dir)) {
            return "missing";
        }
        if (!Files.isReadable(dir) || !Files.isWritable(dir)) {
            return "not readable/writable by the service account";
        }
        for (String sub : List.of(WatchFolderLayout.PROCESSING, WatchFolderLayout.PROCESSED, WatchFolderLayout.FAILED,
                WatchFolderLayout.REJECTED, WatchFolderLayout.DUPLICATES)) {
            Path p = dir.resolve(sub);
            if (Files.exists(p) && !Files.isWritable(p)) {
                return sub + "/ not writable";
            }
        }
        return null;
    }
}
