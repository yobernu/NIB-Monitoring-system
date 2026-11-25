package com.nibbank.monitor.service.ingestion;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class BoundedGzipInputStreamTest {

    private static byte[] gzip(byte[] content) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(bos)) {
            out.write(content);
        }
        return bos.toByteArray();
    }

    private static long drain(InputStream in) throws IOException {
        long n = 0;
        byte[] buf = new byte[8192];
        for (int r; (r = in.read(buf)) > 0; ) {
            n += r;
        }
        return n;
    }

    @Test
    void normalLogsDecompress() throws IOException {
        byte[] log = "2026-10-01 10:00:00 | INFO | n | S | ok\n".repeat(1000).getBytes(StandardCharsets.UTF_8);
        try (InputStream in = BoundedGzipInputStream.open(new ByteArrayInputStream(gzip(log)), 1 << 20, 200)) {
            assertEquals(log.length, drain(in));
        }
    }

    @Test
    void sizeLimit() throws IOException {
        byte[] data = gzip(new byte[2 << 20]);
        IOException e = assertThrows(BoundedGzipInputStream.LimitExceededException.class,
            () -> drain(BoundedGzipInputStream.open(new ByteArrayInputStream(data), 1 << 20, 100_000)));
        assertTrue(e.getMessage().contains("exceeds"));
    }

    @Test
    void ratioLimit() throws IOException {
        byte[] bomb = gzip("a".repeat(32 << 20).getBytes(StandardCharsets.US_ASCII));
        assertThrows(BoundedGzipInputStream.LimitExceededException.class,
            () -> drain(BoundedGzipInputStream.open(new ByteArrayInputStream(bomb), Long.MAX_VALUE, 200)));
    }
}
