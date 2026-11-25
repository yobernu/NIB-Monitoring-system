package com.nibbank.monitor.service.ingestion;

/**
 * Job progress committed atomically with a chunk: absolute position in the file after the chunk
 * ({@code linesRead}, {@code processedBytes} — always the end of a complete entry) plus the increments of entries
 * ingested, filtered as infrastructure noise or below the node's minimum level, skipped (unparseable, orphan lines,
 * rejected by the database), redacted (secrets removed) and future-dated (likely a wrong node time zone).
 * {@code jobId} is null for ingestion that is not tracked as a job.
 */
public record ChunkProgress(Long jobId, long linesRead, long processedBytes, long ingested, long filtered, long skipped,
                            long redacted, long futureDated) {

    public static ChunkProgress untracked() {
        return new ChunkProgress(null, 0, 0, 0, 0, 0, 0, 0);
    }

    public boolean tracked() {
        return jobId != null;
    }
}
