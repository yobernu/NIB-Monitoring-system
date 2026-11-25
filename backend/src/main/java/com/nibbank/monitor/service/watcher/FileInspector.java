package com.nibbank.monitor.service.watcher;

import com.nibbank.monitor.service.ingestion.BoundedGzipInputStream;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipException;

/**
 * Safety checks and fingerprint of a delivered file, done before it is claimed:
 * <ul>
 *   <li>only regular files: symbolic links ({@code LINK_NOT_ALLOWED}) and hard links to other files
 *       ({@code HARD_LINK_NOT_ALLOWED}) are refused, so nobody with write access to a drop folder can make the
 *       service read files it was not given; files are opened with {@code O_NOFOLLOW};</li>
 *   <li>size limit ({@code FILE_TOO_LARGE}), empty files ({@code EMPTY_FILE});</li>
 *   <li>gzip limits ({@code GZIP_LIMIT}) and corrupt archives ({@code CORRUPT_GZIP});</li>
 *   <li>binary content: a NUL byte in the first 8 KiB ({@code BINARY_FILE}).</li>
 * </ul>
 * The fingerprint is the SHA-256 of the <i>content</i> (decompressed for {@code .gz}), so the same log delivered
 * plain and compressed is recognised as a duplicate.
 */
public final class FileInspector {

    public static final String LINK_NOT_ALLOWED = "LINK_NOT_ALLOWED";
    public static final String HARD_LINK_NOT_ALLOWED = "HARD_LINK_NOT_ALLOWED";
    public static final String NOT_A_REGULAR_FILE = "NOT_A_REGULAR_FILE";
    public static final String FILE_TOO_LARGE = "FILE_TOO_LARGE";
    public static final String EMPTY_FILE = "EMPTY_FILE";
    public static final String BINARY_FILE = "BINARY_FILE";
    public static final String CORRUPT_GZIP = "CORRUPT_GZIP";

    private static final int SNIFF = 8192;

    /**
     * {@code rejectCode} null = accepted, with the content checksum and size, and the SHA-256 of the content's first
     * {@code n} bytes for every requested prefix length {@code n} (append detection).
     */
    public record Inspection(String rejectCode, String detail, String checksum, long contentBytes,
                             Map<Long, String> prefixDigests) {

        static Inspection reject(String code, String detail) {
            return new Inspection(code, detail, null, 0, Map.of());
        }

        public boolean accepted() {
            return rejectCode == null;
        }
    }

    private FileInspector() {
    }

    public static Inspection inspect(Path file, boolean gzip, long maxBytes, int maxGzipRatio) throws IOException {
        return inspect(file, gzip, maxBytes, maxGzipRatio, Set.of());
    }

    public static Inspection inspect(Path file, boolean gzip, long maxBytes, int maxGzipRatio, Set<Long> prefixLengths)
            throws IOException {
        BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attrs.isSymbolicLink()) {
            return Inspection.reject(LINK_NOT_ALLOWED, "Symbolic links are not ingested; deliver the file itself.");
        }
        if (!attrs.isRegularFile()) {
            return Inspection.reject(NOT_A_REGULAR_FILE, "Only regular files are ingested.");
        }
        if (linkCount(file) > 1) {
            return Inspection.reject(HARD_LINK_NOT_ALLOWED, "The file has other hard links; deliver a copy, not a link.");
        }
        if (attrs.size() == 0) {
            return Inspection.reject(EMPTY_FILE, "The file is empty.");
        }
        if (attrs.size() > maxBytes) {
            return Inspection.reject(FILE_TOO_LARGE, "The file is larger than the " + maxBytes + "-byte limit.");
        }
        Fingerprint fp;
        try (InputStream in = openContent(file, gzip, maxBytes, maxGzipRatio)) {
            fp = fingerprint(in, prefixLengths);
        } catch (BoundedGzipInputStream.LimitExceededException e) {
            return Inspection.reject(BoundedGzipInputStream.LimitExceededException.GZIP_LIMIT, "Refused: " + e.getMessage() + ".");
        } catch (ZipException | java.io.EOFException e) {
            if (!gzip) {
                throw e;
            }
            return Inspection.reject(CORRUPT_GZIP, "The gzip file is corrupt or truncated.");
        }
        if (fp.size() == 0) {
            return Inspection.reject(EMPTY_FILE, "The file has no content.");
        }
        if (fp.binary()) {
            return Inspection.reject(BINARY_FILE, "The file contains binary data, not log text.");
        }
        return new Inspection(null, null, fp.sha256(), fp.size(), fp.prefixDigests());
    }

    /** SHA-256 of a whole stream, of selected prefixes of it, its size and whether it looks binary. */
    public record Fingerprint(String sha256, long size, Map<Long, String> prefixDigests, boolean binary) {
    }

    public static Fingerprint fingerprint(InputStream in, Set<Long> prefixLengths) throws IOException {
        MessageDigest digest = sha256();
        TreeSet<Long> pending = new TreeSet<>();
        prefixLengths.stream().filter(n -> n != null && n > 0).forEach(pending::add);
        Map<Long, String> prefixes = new HashMap<>();
        long total = 0;
        boolean binary = false;
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (total < SNIFF) {
                for (int i = 0; i < Math.min(n, (int) (SNIFF - total)); i++) {
                    if (buf[i] == 0) {
                        binary = true;
                        break;
                    }
                }
            }
            int off = 0;
            // snapshot the digest exactly at each requested prefix length inside this buffer
            while (!pending.isEmpty() && pending.first() <= total + n) {
                long boundary = pending.pollFirst();
                int upTo = (int) (boundary - total);
                digest.update(buf, off, upTo - off);
                off = upTo;
                prefixes.put(boundary, HexFormat.of().formatHex(cloneOf(digest).digest()));
            }
            digest.update(buf, off, n - off);
            total += n;
        }
        return new Fingerprint(HexFormat.of().formatHex(digest.digest()), total, prefixes, binary);
    }

    private static MessageDigest cloneOf(MessageDigest d) {
        try {
            return (MessageDigest) d.clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException("SHA-256 digest cannot be cloned", e);
        }
    }

    /** The file's content: opened without following links, decompressed (with limits) for gzip files. */
    public static InputStream openContent(Path file, boolean gzip, long maxBytes, int maxGzipRatio) throws IOException {
        InputStream raw = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS);
        if (!gzip) {
            return raw;
        }
        try {
            return BoundedGzipInputStream.open(raw, maxBytes, maxGzipRatio);
        } catch (IOException e) {
            raw.close();
            throw e;
        }
    }

    private static long linkCount(Path file) {
        try {
            Object n = Files.getAttribute(file, "unix:nlink", LinkOption.NOFOLLOW_LINKS);
            return n instanceof Number num ? num.longValue() : 1;
        } catch (UnsupportedOperationException | IllegalArgumentException | IOException e) {
            return 1; // not a POSIX file system
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
