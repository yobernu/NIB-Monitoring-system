package com.nibbank.monitor.service.ingestion;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

/**
 * Decompresses a gzip file with two limits, so a decompression bomb is stopped after a few megabytes instead of
 * filling the disk or the database: at most {@code maxBytes} decompressed bytes, and (once 8 MiB have been produced)
 * a decompressed / compressed ratio of at most {@code maxRatio}. Logs compress about 10-20:1.
 */
public final class BoundedGzipInputStream extends FilterInputStream {

    /** Thrown when a limit is exceeded; the file is refused with this reason code. */
    public static final class LimitExceededException extends IOException {
        public static final String GZIP_LIMIT = "GZIP_LIMIT";

        LimitExceededException(String message) {
            super(message);
        }
    }

    private static final long RATIO_GRACE = 8L << 20;

    private final CountingInputStream compressed;
    private final long maxBytes;
    private final int maxRatio;
    private long produced;

    private BoundedGzipInputStream(GZIPInputStream gzip, CountingInputStream compressed, long maxBytes, int maxRatio) {
        super(gzip);
        this.compressed = compressed;
        this.maxBytes = maxBytes;
        this.maxRatio = maxRatio;
    }

    public static BoundedGzipInputStream open(InputStream raw, long maxBytes, int maxRatio) throws IOException {
        CountingInputStream counting = new CountingInputStream(raw);
        return new BoundedGzipInputStream(new GZIPInputStream(counting, 64 * 1024), counting, maxBytes, maxRatio);
    }

    @Override
    public int read() throws IOException {
        int b = super.read();
        if (b >= 0) {
            account(1);
        }
        return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        int n = super.read(b, off, len);
        if (n > 0) {
            account(n);
        }
        return n;
    }

    @Override
    public long skip(long n) throws IOException {
        long skipped = super.skip(n);
        if (skipped > 0) {
            account(skipped);
        }
        return skipped;
    }

    private void account(long n) throws IOException {
        produced += n;
        if (produced > maxBytes) {
            throw new LimitExceededException("decompressed content exceeds " + maxBytes + " bytes");
        }
        if (produced > RATIO_GRACE && produced > (long) maxRatio * Math.max(1, compressed.count)) {
            throw new LimitExceededException("compression ratio exceeds " + maxRatio + ":1");
        }
    }

    private static final class CountingInputStream extends FilterInputStream {
        long count;

        CountingInputStream(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                count++;
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                count += n;
            }
            return n;
        }
    }
}
