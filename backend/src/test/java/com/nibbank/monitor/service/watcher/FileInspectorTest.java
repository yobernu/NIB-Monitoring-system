package com.nibbank.monitor.service.watcher;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class FileInspectorTest {

    private static String sha(byte[] data, int len) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Arrays.copyOf(data, len)));
    }

    @Test
    void prefixDigestsAreExactAcrossBufferBoundaries() throws Exception {
        byte[] data = new byte[200_000];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) ('a' + i % 26);
        }
        Set<Long> lengths = Set.of(1L, 65_535L, 65_536L, 65_537L, 131_072L, 199_999L, 200_000L, 300_000L);
        FileInspector.Fingerprint fp = FileInspector.fingerprint(new ByteArrayInputStream(data), lengths);
        for (long n : lengths) {
            if (n <= data.length) {
                assertEquals(sha(data, (int) n), fp.prefixDigests().get(n), "prefix " + n);
            } else {
                assertNull(fp.prefixDigests().get(n), "a prefix longer than the content has no digest");
            }
        }
        assertEquals(sha(data, data.length), fp.sha256());
        assertEquals(data.length, fp.size());
        assertFalse(fp.binary());
    }
}
