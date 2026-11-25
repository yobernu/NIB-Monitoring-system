package com.nibbank.monitor.service.watcher;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * A delivered file is ingested only when it has stopped changing: the same size and modification time over at
 * least {@code stableScans} consecutive scans spanning at least {@code minStableMs}. A copy that preserves the
 * source's modification time still changes size while it is written, so it is not picked up half-way.
 * Not thread-safe (used by the single watcher thread).
 */
public final class FileStabilityTracker {

    private record Observation(long size, long mtime, long since, int scans, long firstSeen) {
    }

    private final int stableScans;
    private final long minStableMs;
    private final Map<Path, Observation> seen = new HashMap<>();

    public FileStabilityTracker(int stableScans, long minStableMs) {
        this.stableScans = Math.max(1, stableScans);
        this.minStableMs = Math.max(0, minStableMs);
    }

    /** Records one observation; true once the file has been unchanged long enough. */
    public boolean observe(Path file, long size, long mtime, long nowMs) {
        Observation previous = seen.get(file);
        long firstSeen = previous == null ? nowMs : previous.firstSeen();
        Observation next = previous != null && previous.size() == size && previous.mtime() == mtime
            ? new Observation(size, mtime, previous.since(), previous.scans() + 1, firstSeen)
            : new Observation(size, mtime, nowMs, 1, firstSeen);
        seen.put(file, next);
        return next.scans() >= stableScans && nowMs - next.since() >= minStableMs;
    }

    /** Forgets files that were not listed in the last scan (claimed, moved or deleted). */
    public void retainOnly(Set<Path> present) {
        seen.keySet().retainAll(present);
    }

    public void forget(Path file) {
        seen.remove(file);
    }

    /** When the file was first seen (it may have kept changing since); -1 when unknown. */
    public long firstSeenMs(Path file) {
        Observation o = seen.get(file);
        return o == null ? -1 : o.firstSeen();
    }

    /** Files seen but not yet stable (for the ingestion status view). */
    public int pending() {
        return (int) seen.values().stream().filter(o -> o.scans() < stableScans).count();
    }
}
