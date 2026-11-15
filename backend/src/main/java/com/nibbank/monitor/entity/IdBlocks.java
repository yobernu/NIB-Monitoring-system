package com.nibbank.monitor.entity;

/**
 * Pooled identifier blocks for the high-volume telemetry tables (logs, traces, hops, alerts).
 * <p>
 * IDENTITY columns force Hibernate to INSERT each row immediately to learn its key, which disables
 * JDBC batching. A table generator hands out blocks of {@link #BLOCK_SIZE} keys instead, so a chunk
 * of log lines is written with a handful of multi-row INSERT statements.
 * <p>
 * The table and its seed rows are created by migration V2. Hibernate's pooled optimizer treats the
 * stored value as the <em>upper</em> bound of the next block, so seeds must be at least
 * {@code MAX(id) + BLOCK_SIZE + 1}. Never change {@link #BLOCK_SIZE} without reseeding.
 */
public final class IdBlocks {

    public static final String TABLE = "id_generators";
    public static final String NAME_COLUMN = "gen_name";
    public static final String VALUE_COLUMN = "next_val";
    public static final int BLOCK_SIZE = 500;

    private IdBlocks() {
    }
}
