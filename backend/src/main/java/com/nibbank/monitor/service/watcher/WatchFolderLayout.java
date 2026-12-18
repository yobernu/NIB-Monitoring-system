package com.nibbank.monitor.service.watcher;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Layout of one watch folder:
 * <pre>
 * root/                       files delivered flat (routed by node file-name patterns)
 * root/&lt;node&gt;/...            files delivered per node (up to the configured depth)
 * root/&lt;node&gt;/history/...    the same, stored as history: an archive, not live telemetry
 * root/processing/&lt;node&gt;/    claimed files being ingested           &lt;jobId&gt;_&lt;name&gt;
 * root/processed|failed|rejected|duplicates/&lt;node | _unrouted&gt;/   archived files   &lt;jobId&gt;_&lt;name&gt;
 * </pre>
 * Archive names start with the job id, so they are unique and never overwrite each other. Moves are atomic
 * renames inside the same file system; an existing target is never replaced.
 */
public final class WatchFolderLayout {

    public static final String PROCESSING = "processing";
    public static final String PROCESSED = "processed";
    public static final String FAILED = "failed";
    public static final String REJECTED = "rejected";
    public static final String DUPLICATES = "duplicates";
    /** Archive folder of files that could not be attributed to a node. */
    public static final String UNROUTED = "_unrouted";
    /**
     * A sub-folder of a node's drop folder whose files are stored as history whatever their time stamps say:
     * the operator's own statement that this is an archive, not telemetry arriving as it happens.
     */
    public static final String HISTORY = "history";

    private static final Set<String> RESERVED = Set.of(PROCESSING, PROCESSED, FAILED, REJECTED, DUPLICATES);
    private static final Set<PosixFilePermission> PRIVATE = PosixFilePermissions.fromString("rwx------");

    private final Path root;

    public WatchFolderLayout(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    public static boolean isReserved(String topLevelName) {
        return RESERVED.contains(topLevelName.toLowerCase(Locale.ROOT));
    }

    /**
     * Whether a delivery is a declared archive: a {@code history} folder anywhere below the node's own folder
     * ({@code nib-t24-core01/history/2026-09.log}, {@code nib-t24-core01/history/september/week-1.log}).
     * The first segment names the node, so a node called "history" is not mistaken for one.
     *
     * @param relative the file's path relative to the watch folder, as {@link #relative(Path)} gives it
     */
    public static boolean isHistoryDelivery(String relative) {
        String[] segments = relative == null ? new String[0] : relative.split("/");
        for (int i = 1; i < segments.length - 1; i++) {
            if (HISTORY.equalsIgnoreCase(segments[i])) {
                return true;
            }
        }
        return false;
    }

    /** Creates the application's own folders (private to the service account where POSIX permissions exist). */
    public void prepare() throws IOException {
        Files.createDirectories(root);
        for (String dir : RESERVED) {
            Path p = root.resolve(dir);
            if (!Files.isDirectory(p)) {
                Files.createDirectories(p);
                restrict(p);
            }
        }
    }

    private static void restrict(Path dir) {
        try {
            Files.setPosixFilePermissions(dir, PRIVATE);
        } catch (UnsupportedOperationException | IOException e) {
            // non-POSIX file system: the folder ACLs set at installation apply
        }
    }

    public Path processingTarget(String node, long jobId, String fileName) {
        return root.resolve(PROCESSING).resolve(node).resolve(jobId + "_" + fileName);
    }

    public Path archiveTarget(String bucket, String node, long jobId, String fileName) {
        return root.resolve(bucket).resolve(node == null ? UNROUTED : node).resolve(jobId + "_" + fileName);
    }

    public boolean isInProcessing(Path p) {
        return p.toAbsolutePath().normalize().startsWith(root.resolve(PROCESSING));
    }

    /** Path relative to the watch folder with '/' separators (stored on jobs; never an absolute path). */
    public String relative(Path p) {
        return root.relativize(p.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    /** The layout of a claimed file, from its own path {@code <root>/processing/<node>/<file>}. */
    public static Optional<WatchFolderLayout> ofClaimed(Path claimed) {
        Path p = claimed.toAbsolutePath().normalize();
        Path nodeDir = p.getParent();
        Path processing = nodeDir == null ? null : nodeDir.getParent();
        if (processing == null || processing.getParent() == null || !PROCESSING.equals(processing.getFileName().toString())) {
            return Optional.empty();
        }
        return Optional.of(new WatchFolderLayout(processing.getParent()));
    }

    /** Atomic rename that never replaces an existing file (rename(2) would). */
    public static void moveAtomically(Path source, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileAlreadyExistsException(target.getFileName().toString());
        }
        Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
    }
}
