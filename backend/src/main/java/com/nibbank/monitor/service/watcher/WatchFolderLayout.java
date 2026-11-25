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
