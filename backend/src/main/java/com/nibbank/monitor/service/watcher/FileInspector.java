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
import java.util.HexFormat;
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

    /** {@code rejectCode} null = accepted, with the content checksum and size. */
    public record Inspection(String rejectCode, String detail, String checksum, long contentBytes) {

        static Inspection reject(String code, String detail) {
            return new Inspection(code, detail, null, 0);
        }

        public boolean accepted() {
            return rejectCode == null;
        }
    }

    private FileInspector() {
    }

    public static Inspection inspect(Path file, boolean gzip, long maxBytes, int maxGzipRatio) throws IOException {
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
        MessageDigest digest = sha256();
        long total = 0;
        boolean binary = false;
        byte[] buf = new byte[64 * 1024];
        try (InputStream in = openContent(file, gzip, maxBytes, maxGzipRatio)) {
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
                digest.update(buf, 0, n);
                total += n;
            }
        } catch (BoundedGzipInputStream.LimitExceededException e) {
            return Inspection.reject(BoundedGzipInputStream.LimitExceededException.GZIP_LIMIT, "Refused: " + e.getMessage() + ".");
        } catch (ZipException | java.io.EOFException e) {
            if (!gzip) {
                throw e;
            }
            return Inspection.reject(CORRUPT_GZIP, "The gzip file is corrupt or truncated.");
        }
        if (total == 0) {
            return Inspection.reject(EMPTY_FILE, "The file has no content.");
        }
        if (binary) {
            return Inspection.reject(BINARY_FILE, "The file contains binary data, not log text.");
        }
        return new Inspection(null, null, HexFormat.of().formatHex(digest.digest()), total);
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
