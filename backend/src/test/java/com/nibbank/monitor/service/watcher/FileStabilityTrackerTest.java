package com.nibbank.monitor.service.watcher;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class FileStabilityTrackerTest {

    private final Path f = Path.of("node/app.log");

    @Test
    @DisplayName("Stable = unchanged size and mtime over N scans spanning the minimum time")
    void stableAfterScansAndTime() {
        FileStabilityTracker t = new FileStabilityTracker(2, 5000);
        assertFalse(t.observe(f, 10, 1, 0));
        assertFalse(t.observe(f, 10, 1, 3000), "two scans, but only 3 s");
        assertTrue(t.observe(f, 10, 1, 5000));
    }

    @Test
    @DisplayName("A copy that keeps the source mtime still changes size: the clock restarts")
    void growingFileRestarts() {
        FileStabilityTracker t = new FileStabilityTracker(2, 0);
        assertFalse(t.observe(f, 10, 1, 0));
        assertFalse(t.observe(f, 20, 1, 1000));
        assertTrue(t.observe(f, 20, 1, 2000));
    }

    @Test
    void forgetsVanishedFiles() {
        FileStabilityTracker t = new FileStabilityTracker(2, 0);
        t.observe(f, 10, 1, 0);
        assertEquals(1, t.pending());
        t.retainOnly(Set.of());
        assertEquals(0, t.pending());
        assertFalse(t.observe(f, 10, 1, 1000), "observation history was dropped");
    }
}
