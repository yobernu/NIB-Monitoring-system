package com.nibbank.monitor.service.watcher;

import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.IngestionJob.Status;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.RuleAlertPublisher;
import com.nibbank.monitor.service.SettingsService;
import com.nibbank.monitor.settings.SettingKeys;
import com.nibbank.monitor.service.ingestion.IngestionDispatcher;
import com.nibbank.monitor.service.ingestion.IngestionJobRegistry;
import com.nibbank.monitor.service.ingestion.IngestionJobRunner;
import com.nibbank.monitor.util.LogSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.function.IntSupplier;

/**
 * FR-1.1 folder watcher — the production data path ("files dropped into folders").
 * <p>
 * Every {@code nib.log.watcher.interval-ms} each watch folder is listed (never following links): files in node
 * sub-folders (up to {@code max-depth} levels below the node folder) and flat files. Files still being copied
 * ({@code *.part}, {@code *.tmp}, dot files…) are ignored; a file is taken only once it is stable
 * ({@link FileStabilityTracker}). A stable file is then:
 * <ol>
 *   <li>routed to its node ({@link NodeRouter}) and checked ({@link WatchFilePolicy}, {@link FileInspector});
 *       anything that cannot be ingested becomes a REJECTED job and is moved to {@code rejected/} — nothing is
 *       ignored silently;</li>
 *   <li>registered under the node's lock ({@link IngestionJobRegistry}): the same content already ingested or
 *       pending for the node becomes a DUPLICATE job ({@code duplicates/}); otherwise a CLAIMING job fixes the
 *       processing path, the file is moved there atomically and the job is QUEUED for the
 *       {@link IngestionDispatcher}, which archives it to {@code processed/} or {@code failed/} when done.</li>
 * </ol>
 * At start-up, claims interrupted by a crash are completed or undone and files found in {@code processing/}
 * without a job are taken again, so every file is owned by exactly one job.
 */
@Component
public class ScheduledLogWatcher {

    private static final Logger log = LoggerFactory.getLogger(ScheduledLogWatcher.class);
    private static final Pattern JOB_PREFIX = Pattern.compile("^\\d+_");

    private final WatchFolders folders;
    private final ServerNodeRepository nodes;
    private final IngestionJobRepository jobs;
    private final IngestionJobRegistry registry;
    private final IngestionJobRunner runner;
    private final IngestionDispatcher dispatcher;
    private final RuleAlertPublisher alerts;
    private final Clock clock;
    private final IntSupplier maxDepth;
    private final String nodeFolderPermissions;
    private final FileStabilityTracker tracker;
    /** Files whose rejection or claim could not be moved: skipped until they change (avoids a job per scan). */
    private final Map<Path, String> stuck = new HashMap<>();
    private final Map<Path, Map<String, Backlog>> backlogByFolder = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile boolean ready;
    private volatile Instant lastScanAt;
    private volatile String lastScanProblem;

    @Autowired
    public ScheduledLogWatcher(WatchFolders folders, ServerNodeRepository nodes, IngestionJobRepository jobs,
                               IngestionJobRegistry registry, IngestionJobRunner runner, IngestionDispatcher dispatcher,
                               RuleAlertPublisher alerts, Clock clock, SettingsService settings,
                               @Value("${nib.log.watcher.node-folder-permissions:rwxrwx---}") String nodeFolderPermissions) {
        this(folders, nodes, jobs, registry, runner, dispatcher, alerts, clock,
            new FileStabilityTracker(() -> settings.integer(SettingKeys.WATCHER_STABLE_SCANS),
                () -> settings.number(SettingKeys.WATCHER_MIN_STABLE_MS)),
            () -> settings.integer(SettingKeys.WATCHER_MAX_DEPTH), nodeFolderPermissions);
    }

    /** Fixed stability rules (tests). */
    public ScheduledLogWatcher(WatchFolders folders, ServerNodeRepository nodes, IngestionJobRepository jobs,
                               IngestionJobRegistry registry, IngestionJobRunner runner, IngestionDispatcher dispatcher,
                               RuleAlertPublisher alerts, Clock clock,
                               int stableScans, long minStableMs, int maxDepth, String nodeFolderPermissions) {
        this(folders, nodes, jobs, registry, runner, dispatcher, alerts, clock,
            new FileStabilityTracker(stableScans, minStableMs), () -> maxDepth, nodeFolderPermissions);
    }

    private ScheduledLogWatcher(WatchFolders folders, ServerNodeRepository nodes, IngestionJobRepository jobs,
                                IngestionJobRegistry registry, IngestionJobRunner runner, IngestionDispatcher dispatcher,
                                RuleAlertPublisher alerts, Clock clock, FileStabilityTracker tracker,
                                IntSupplier maxDepth, String nodeFolderPermissions) {
        this.folders = folders;
        this.nodes = nodes;
        this.jobs = jobs;
        this.registry = registry;
        this.runner = runner;
        this.dispatcher = dispatcher;
        this.alerts = alerts;
        this.clock = clock;
        this.maxDepth = maxDepth;
        this.nodeFolderPermissions = nodeFolderPermissions;
        this.tracker = tracker;
    }

    /** Folder levels searched below a node folder right now (settings page). */
    private int maxDepth() {
        return Math.max(0, maxDepth.getAsInt());
    }

    // ------------------------------------------------------------------ lifecycle

    @EventListener(ApplicationReadyEvent.class)
    public void startUp() {
        for (WatchFolderLayout layout : folders.layouts()) {
            try {
                layout.prepare();
                for (ServerNode n : nodes.findAll()) {
                    createNodeFolder(layout, n.getName());
                }
                recover(layout);
                log.info("Log watcher monitoring '{}'", layout.root());
            } catch (IOException | RuntimeException e) {
                lastScanProblem = "Watch folder " + layout.root() + " is not usable: " + e.getMessage();
                log.error("Watch folder '{}' could not be prepared: {}", layout.root(), e.getMessage());
            }
        }
        ready = true;
    }

    /** A node registered by an administrator gets its drop folder at once. */
    @TransactionalEventListener(fallbackExecution = true)
    public void onNodeRegistered(NodeRegisteredEvent event) {
        for (WatchFolderLayout layout : folders.layouts()) {
            createNodeFolder(layout, event.nodeName());
        }
    }

    /** The node's drop folder and, inside it, the history folder for archives (both left alone if they exist). */
    private void createNodeFolder(WatchFolderLayout layout, String node) {
        createDeliveryFolder(layout.root().resolve(node), node);
        createDeliveryFolder(layout.root().resolve(node).resolve(WatchFolderLayout.HISTORY), node);
    }

    private void createDeliveryFolder(Path dir, String node) {
        if (Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try {
            Files.createDirectories(dir);
            try {
                // explicit: a service UMask of 0077 would otherwise lock the delivery account out
                Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString(nodeFolderPermissions));
            } catch (UnsupportedOperationException e) {
                // non-POSIX file system: folder ACLs set at installation apply
            }
        } catch (IOException | IllegalArgumentException e) {
            log.warn("Could not create the drop folder for node {}: {}", node, e.getMessage());
        }
    }

    // ------------------------------------------------------------------ scanning

    @Scheduled(fixedDelayString = "${nib.log.watcher.interval-ms:3000}", initialDelayString = "${nib.log.watcher.initial-delay-ms:3000}")
    public void scanAndIngestLogs() {
        if (!ready) {
            return;
        }
        for (WatchFolderLayout layout : folders.layouts()) {
            scan(layout);
        }
    }

    /** One pass over one watch folder. */
    public void scan(WatchFolderLayout layout) {
        try {
            layout.prepare();
            List<ServerNode> registered = nodes.findAll();
            Map<Path, BasicFileAttributes> found = list(layout);
            tracker.retainOnly(found.keySet());
            stuck.keySet().retainAll(found.keySet());
            long now = clock.millis();
            Map<String, Backlog> waiting = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (Map.Entry<Path, BasicFileAttributes> e : found.entrySet()) {
                Path file = e.getKey();
                BasicFileAttributes a = e.getValue();
                String state = a.size() + ":" + a.lastModifiedTime().toMillis();
                boolean isStuck = state.equals(stuck.get(file));
                boolean taken = !isStuck && tracker.observe(file, a.size(), a.lastModifiedTime().toMillis(), now);
                if (taken) {
                    process(layout, file, a, registered);
                    tracker.forget(file);
                    continue;
                }
                NodeRouter.Route route = NodeRouter.route(layout.root().relativize(file), registered);
                String key = route.routed() ? route.node().getName() : WatchFolderLayout.UNROUTED;
                long firstSeen = tracker.firstSeenMs(file);
                waiting.merge(key, new Backlog(1, a.size(), firstSeen < 0 ? now : firstSeen, isStuck ? 1 : 0), Backlog::plus);
            }
            backlogByFolder.put(layout.root(), Map.copyOf(waiting));
            lastScanAt = clock.instant();
            lastScanProblem = null;
        } catch (IOException | RuntimeException e) {
            lastScanProblem = "Scan of " + layout.root() + " failed: " + e.getMessage();
            log.error("Scan of watch folder '{}' failed: {}", layout.root(), e.toString());
        }
    }

    private Map<Path, BasicFileAttributes> list(WatchFolderLayout layout) throws IOException {
        Path root = layout.root();
        Map<Path, BasicFileAttributes> found = new HashMap<>();
        Files.walkFileTree(root, EnumSet.noneOf(java.nio.file.FileVisitOption.class), maxDepth() + 2, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (dir.equals(root)) {
                    return FileVisitResult.CONTINUE;
                }
                String name = dir.getFileName().toString();
                Path rel = root.relativize(dir);
                if (name.startsWith(".") || (rel.getNameCount() == 1 && WatchFolderLayout.isReserved(name))) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (!attrs.isDirectory() && WatchFilePolicy.classify(file.getFileName().toString()) != WatchFilePolicy.Kind.IGNORE) {
                    found.put(file, attrs);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                log.warn("Watcher cannot read '{}': {}", LogSanitizer.clean(root.relativize(file).toString()), exc.getMessage());
                return FileVisitResult.CONTINUE;
            }
        });
        return found;
    }

    private void process(WatchFolderLayout layout, Path file, BasicFileAttributes attrs, List<ServerNode> registered) {
        String name = file.getFileName().toString();
        String rel = layout.relative(file);
        NodeRouter.Route route = NodeRouter.route(layout.root().relativize(file), registered);
        String node = route.routed() ? route.node().getName() : null;
        String format = route.routed() ? route.node().getLogFormat() : null;
        try {
            if (!route.routed()) {
                reject(layout, file, attrs, node, format, route.reasonCode(), route.detail());
                return;
            }
            WatchFilePolicy.Kind kind = WatchFilePolicy.classify(name);
            if (kind == WatchFilePolicy.Kind.ARCHIVE_NOT_SUPPORTED) {
                reject(layout, file, attrs, node, format, WatchFilePolicy.ARCHIVE_NOT_SUPPORTED,
                    "Archives (.zip, .7z, .rar, .tar) are not ingested; deliver .log files, optionally gzip-compressed (.log.gz).");
                return;
            }
            if (kind == WatchFilePolicy.Kind.UNSUPPORTED_FILE_TYPE) {
                reject(layout, file, attrs, node, format, WatchFilePolicy.UNSUPPORTED_FILE_TYPE,
                    "Only .log, .txt and .csv files (optionally rotated, e.g. .log.1, or .gz) are ingested.");
                return;
            }
            FileInspector.Inspection inspection = FileInspector.inspect(file, kind == WatchFilePolicy.Kind.GZIP,
                folders.maxFileBytes(), folders.maxGzipRatio(), registry.candidatePrefixLengths(node));
            if (!inspection.accepted()) {
                reject(layout, file, attrs, node, format, inspection.rejectCode(), inspection.detail());
                return;
            }
            claim(layout, file, attrs, name, node, format, inspection, rel);
        } catch (IOException e) {
            log.error("Watcher could not process '{}': {}", LogSanitizer.clean(rel), e.getMessage());
        }
    }

    private void claim(WatchFolderLayout layout, Path file, BasicFileAttributes attrs, String name, String node, String format,
                       FileInspector.Inspection inspection, String rel) {
        // A file delivered into the node's history folder is an archive by the operator's own statement, so it is
        // stored as history whatever its time stamps say. Everything else is classified entry by entry on arrival.
        boolean online = !WatchFolderLayout.isHistoryDelivery(rel);
        IngestionJobRegistry.Claim claim = registry.claimWatcherFile(layout, name, node, format, inspection.checksum(),
            inspection.contentBytes(), rel, inspection.prefixDigests(), null, online);
        IngestionJob job = claim.job();
        if (job.getExtendsJobId() != null) {
            log.info("'{}' continues job #{} for {}: the first {} bytes were already ingested", LogSanitizer.clean(rel),
                job.getExtendsJobId(), node, job.getStartOffset());
        }
        if (claim.isDuplicate()) {
            Path target = layout.archiveTarget(WatchFolderLayout.DUPLICATES, node, job.getId(), name);
            if (move(file, target, attrs)) {
                registry.archived(job.getId(), target.toString());
            }
            log.info("'{}' has the same content as job #{} for {}; recorded as duplicate job #{}", LogSanitizer.clean(rel),
                claim.duplicateOf().getId(), node, job.getId());
            return;
        }
        Path target = Path.of(job.getSpoolPath());
        if (!move(file, target, attrs)) {
            registry.abandonClaim(job.getId());
            return;
        }
        registry.claimed(job.getId());
        log.info("Watcher claimed '{}' for {} (job #{})", LogSanitizer.clean(rel), node, job.getId());
        dispatcher.wakeUp();
    }

    private void reject(WatchFolderLayout layout, Path file, BasicFileAttributes attrs, String node, String format,
                        String reasonCode, String detail) {
        String name = file.getFileName().toString();
        String rel = layout.relative(file);
        IngestionJob job = registry.recordRejected(name, node, format, reasonCode, detail, rel, attrs.size());
        Path target = layout.archiveTarget(WatchFolderLayout.REJECTED, node, job.getId(), name);
        if (move(file, target, attrs)) {
            registry.archived(job.getId(), target.toString());
        }
        String where = node == null ? WatchFolderLayout.UNROUTED : node;
        log.warn("Watcher rejected '{}' ({}): {}", LogSanitizer.clean(rel), reasonCode, detail);
        alerts.raise("INGESTION_REJECTED:" + where, AlertSeverity.MEDIUM, where, null, null,
            "[File rejected] " + name + " (" + reasonCode + ")",
            "File '" + rel + "' (job #" + job.getId() + ") was not ingested: " + detail + " It was moved to rejected/" + where + "/.");
    }

    /** Atomic move; on failure the file is left in place and skipped until it changes. */
    private boolean move(Path source, Path target, BasicFileAttributes attrs) {
        try {
            WatchFolderLayout.moveAtomically(source, target);
            return true;
        } catch (IOException e) {
            stuck.put(source, attrs.size() + ":" + attrs.lastModifiedTime().toMillis());
            log.error("Watcher could not move '{}' to '{}': {}", source.getFileName(), target.getParent(), e.toString());
            return false;
        }
    }

    // ------------------------------------------------------------------ crash recovery

    /**
     * Completes or undoes claims cut short by a crash, archives files of finished jobs that were not moved, and
     * takes again files found in processing/ that no job owns.
     */
    void recover(WatchFolderLayout layout) throws IOException {
        for (IngestionJob job : jobs.findByStatusOrderByIdAsc(Status.CLAIMING)) {
            Path spool = job.getSpoolPath() == null ? null : Path.of(job.getSpoolPath());
            if (spool == null || !layout.isInProcessing(spool)) {
                continue;
            }
            if (Files.exists(spool, LinkOption.NOFOLLOW_LINKS)) {
                registry.claimed(job.getId());
                log.info("Claim of job #{} completed after restart", job.getId());
            } else {
                registry.abandonClaim(job.getId()); // the file is still in the drop folder and is claimed again
            }
        }
        Path processing = layout.root().resolve(WatchFolderLayout.PROCESSING);
        if (!Files.isDirectory(processing)) {
            return;
        }
        Set<IngestionJob.Status> pending = EnumSet.of(Status.CLAIMING, Status.QUEUED, Status.RUNNING, Status.RETRYING);
        Set<IngestionJob.Status> terminal = EnumSet.of(Status.COMPLETED, Status.FAILED, Status.REJECTED, Status.DUPLICATE);
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(processing, 2)) {
            walk.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).forEach(files::add);
        }
        List<ServerNode> registered = nodes.findAll();
        Set<String> nodeNames = new HashSet<>();
        registered.forEach(n -> nodeNames.add(n.getName()));
        for (Path file : files) {
            String path = file.toString();
            if (jobs.findFirstBySpoolPathAndStatusIn(path, pending).isPresent()) {
                continue;
            }
            var finished = jobs.findFirstBySpoolPathAndStatusIn(path, terminal);
            if (finished.isPresent()) {
                runner.archive(finished.get(), file);
                continue;
            }
            Path rel = processing.relativize(file);
            String node = rel.getNameCount() == 2 && nodeNames.contains(rel.getName(0).toString()) ? rel.getName(0).toString() : null;
            BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            String name = JOB_PREFIX.matcher(file.getFileName().toString()).replaceFirst("");
            log.warn("File '{}' in processing/ has no job; taking it again", LogSanitizer.clean(layout.relative(file)));
            if (node == null) {
                reject(layout, file, attrs, null, null, NodeRouter.UNKNOWN_NODE, "Found in processing/ without a job or a registered node folder.");
                continue;
            }
            ServerNode n = registered.stream().filter(s -> s.getName().equals(node)).findFirst().orElseThrow();
            FileInspector.Inspection inspection = FileInspector.inspect(file, WatchFilePolicy.isGzip(name), folders.maxFileBytes(),
                folders.maxGzipRatio(), registry.candidatePrefixLengths(node));
            if (!inspection.accepted()) {
                reject(layout, file, attrs, node, n.getLogFormat(), inspection.rejectCode(), inspection.detail());
                continue;
            }
            claim(layout, file, attrs, name, node, n.getLogFormat(), inspection, layout.relative(file));
        }
    }

    // ------------------------------------------------------------------ status

    /**
     * Files of one node (or {@code _unrouted}) waiting in the drop folders at the last scan: not yet stable, or
     * stuck (could not be moved).
     *
     * @param oldestSeenMs when the longest-waiting of them was first seen
     */
    public record Backlog(int files, long bytes, long oldestSeenMs, int stuck) {

        Backlog plus(Backlog o) {
            return new Backlog(files + o.files, bytes + o.bytes, Math.min(oldestSeenMs, o.oldestSeenMs), stuck + o.stuck);
        }
    }

    /** Per node (or {@code _unrouted}): files waiting in the drop folders at the last scan of all watch folders. */
    public Map<String, Backlog> backlog() {
        Map<String, Backlog> all = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        backlogByFolder.values().forEach(m -> m.forEach((k, v) -> all.merge(k, v, Backlog::plus)));
        return all;
    }

    /** Watcher state for health checks and the ingestion status view. */
    public record WatcherStatus(Instant lastScanAt, String problem, int unstableFiles, int stuckFiles, List<String> folders) {
    }

    public WatcherStatus status() {
        return new WatcherStatus(lastScanAt, lastScanProblem, tracker.pending(), stuck.size(),
            folders.layouts().stream().map(l -> l.root().toString()).toList());
    }
}
