package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.IngestionJob.Status;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.watcher.ScheduledLogWatcher;
import com.nibbank.monitor.service.watcher.WatchFolderLayout;
import com.nibbank.monitor.service.watcher.WatchFolders;
import com.nibbank.monitor.service.SettingsService;
import com.nibbank.monitor.settings.SettingKeys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.LongSupplier;

/**
 * The state of the folder data path in one view (GET /api/ingestion/status) and the facts the ingestion rules
 * alert on: watcher scans, free disk, files waiting per node, pending and recent jobs, silent nodes.
 * Server-side paths are never exposed — folders are named by their last path element only.
 */
@Service
public class IngestionStatusService {

    private static final EnumSet<Status> PENDING = EnumSet.of(Status.CLAIMING, Status.QUEUED, Status.RUNNING, Status.RETRYING);
    private static final EnumSet<Status> FINAL = EnumSet.of(Status.COMPLETED, Status.FAILED, Status.REJECTED, Status.DUPLICATE);

    private final ServerNodeRepository nodes;
    private final IngestionJobRepository jobs;
    private final ScheduledLogWatcher watcher;
    private final WatchFolders folders;
    private final IngestionDispatcher dispatcher;
    private final Clock clock;
    /** Read per status read, so the low-disk floor can be changed on the settings page. */
    private final LongSupplier minFreeBytes;
    private final Path spoolDir;
    private volatile LocalDateTime startedAt;

    @Autowired
    public IngestionStatusService(ServerNodeRepository nodes, IngestionJobRepository jobs, ScheduledLogWatcher watcher,
                                  WatchFolders folders, IngestionDispatcher dispatcher, Clock clock,
                                  SettingsService settings,
                                  @Value("${nib.ingestion.spool-dir:./data/spool}") String spoolDir) {
        this(nodes, jobs, watcher, folders, dispatcher, clock,
            () -> settings.number(SettingKeys.INGESTION_MIN_FREE_BYTES), spoolDir);
    }

    /** Fixed low-disk floor (tests). */
    public IngestionStatusService(ServerNodeRepository nodes, IngestionJobRepository jobs, ScheduledLogWatcher watcher,
                                  WatchFolders folders, IngestionDispatcher dispatcher, Clock clock,
                                  long minFreeBytes, String spoolDir) {
        this(nodes, jobs, watcher, folders, dispatcher, clock, () -> minFreeBytes, spoolDir);
    }

    private IngestionStatusService(ServerNodeRepository nodes, IngestionJobRepository jobs, ScheduledLogWatcher watcher,
                                   WatchFolders folders, IngestionDispatcher dispatcher, Clock clock,
                                   LongSupplier minFreeBytes, String spoolDir) {
        this.nodes = nodes;
        this.jobs = jobs;
        this.watcher = watcher;
        this.folders = folders;
        this.dispatcher = dispatcher;
        this.clock = clock;
        this.minFreeBytes = minFreeBytes;
        this.spoolDir = Paths.get(spoolDir).toAbsolutePath().normalize();
        this.startedAt = LocalDateTime.now(clock);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void started() {
        startedAt = LocalDateTime.now(clock);
    }

    /** Free space of one storage area (a watch folder or the upload spool). */
    public record Disk(String name, Long freeBytes, Long totalBytes, boolean low, String problem) {
    }

    public List<Disk> disks() {
        List<Disk> disks = new ArrayList<>();
        for (WatchFolderLayout l : folders.layouts()) {
            disks.add(disk(String.valueOf(l.root().getFileName()), l.root()));
        }
        disks.add(disk("upload spool", spoolDir));
        return disks;
    }

    private Disk disk(String name, Path dir) {
        try {
            Path existing = dir;
            while (existing != null && !Files.exists(existing)) {
                existing = existing.getParent();
            }
            if (existing == null) {
                return new Disk(name, null, null, false, "missing");
            }
            FileStore store = Files.getFileStore(existing);
            long free = store.getUsableSpace();
            return new Disk(name, free, store.getTotalSpace(), free < minFreeBytes(), null);
        } catch (IOException | SecurityException e) {
            return new Disk(name, null, null, false, "not readable");
        }
    }

    /** A node with an expected delivery interval is silent when nothing arrived for twice that interval. */
    public boolean isSilent(ServerNode node, LocalDateTime now) {
        Integer interval = node.getExpectedIntervalMinutes();
        if (interval == null || interval <= 0) {
            return false;
        }
        LocalDateTime last = node.getLastFileReceivedAt() != null ? node.getLastFileReceivedAt() : startedAt;
        return last.isBefore(now.minusMinutes(2L * interval));
    }

    public long minFreeBytes() {
        return minFreeBytes.getAsLong();
    }

    public Map<String, Object> status() {
        LocalDateTime now = LocalDateTime.now(clock);
        Map<String, long[]> pending = counts(jobs.countByNodeAndStatus(PENDING), PENDING);
        Map<String, long[]> recent = counts(jobs.countFinishedByNodeAndStatus(now.minusHours(24), FINAL), FINAL);
        Map<String, ScheduledLogWatcher.Backlog> backlog = watcher.backlog();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("generatedAt", now);
        ScheduledLogWatcher.WatcherStatus w = watcher.status();
        Map<String, Object> scan = new LinkedHashMap<>();
        scan.put("lastScanAt", w.lastScanAt());
        scan.put("lastScanAgeSeconds", w.lastScanAt() == null ? null : Duration.between(w.lastScanAt(), clock.instant()).toSeconds());
        scan.put("problem", w.problem());
        scan.put("unstableFiles", w.unstableFiles());
        scan.put("stuckFiles", w.stuckFiles());
        scan.put("watchFolders", folders.layouts().size());
        body.put("watcher", scan);
        body.put("disks", disks());
        IngestionDispatcher.Snapshot d = dispatcher.snapshot();
        body.put("workers", Map.of("total", d.workers(), "busy", d.busy(), "available", d.available()));

        List<Map<String, Object>> perNode = new ArrayList<>();
        for (ServerNode n : nodes.findAll()) {
            long[] p = pending.getOrDefault(n.getName(), new long[PENDING.size()]);
            long[] r = recent.getOrDefault(n.getName(), new long[FINAL.size()]);
            ScheduledLogWatcher.Backlog b = backlog.get(n.getName());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", n.getName());
            row.put("displayName", n.getDisplayName());
            row.put("waitingFiles", b == null ? 0 : b.files());
            row.put("waitingBytes", b == null ? 0 : b.bytes());
            row.put("oldestWaitingMinutes", b == null ? null : Duration.between(Instant.ofEpochMilli(b.oldestSeenMs()), clock.instant()).toMinutes());
            row.put("stuckFiles", b == null ? 0 : b.stuck());
            row.put("queued", p[1] + p[0]);
            row.put("running", p[2]);
            row.put("retrying", p[3]);
            row.put("completed24h", r[0]);
            row.put("failed24h", r[1]);
            row.put("rejected24h", r[2]);
            row.put("duplicates24h", r[3]);
            row.put("lastFileReceivedAt", n.getLastFileReceivedAt());
            row.put("expectedIntervalMinutes", n.getExpectedIntervalMinutes());
            row.put("silent", isSilent(n, now));
            perNode.add(row);
        }
        body.put("nodes", perNode);
        ScheduledLogWatcher.Backlog u = backlog.get(WatchFolderLayout.UNROUTED);
        long[] ur = recent.getOrDefault("", new long[FINAL.size()]);
        body.put("unrouted", Map.of("waitingFiles", u == null ? 0 : u.files(), "rejected24h", ur[2]));
        return body;
    }

    /** [server or "" for none] → counts in the order of {@code statuses}. */
    private static Map<String, long[]> counts(List<Object[]> rows, EnumSet<Status> statuses) {
        List<Status> order = new ArrayList<>(statuses);
        Map<String, long[]> out = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Object[] row : rows) {
            String server = row[0] == null ? "" : (String) row[0];
            int idx = order.indexOf((Status) row[1]);
            if (idx >= 0) {
                out.computeIfAbsent(server, k -> new long[order.size()])[idx] += ((Number) row[2]).longValue();
            }
        }
        return out;
    }
}
