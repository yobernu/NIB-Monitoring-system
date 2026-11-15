package com.nibbank.monitor.service.ingestion;

/**
 * Job progress committed atomically with a chunk: absolute position in the file after the chunk
 * ({@code linesRead}, {@code processedBytes}) plus the increments of ingested lines, lines filtered as
 * infrastructure noise and lines skipped because they could not be parsed or stored.
 * {@code jobId} is null for ingestion that is not tracked as a job.
 */
public record ChunkProgress(Long jobId, long linesRead, long processedBytes, long ingested, long filtered, long skipped) {

    public static ChunkProgress untracked() {
        return new ChunkProgress(null, 0, 0, 0, 0, 0);
    }

    public boolean tracked() {
        return jobId != null;
    }
}
