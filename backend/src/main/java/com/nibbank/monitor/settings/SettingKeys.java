package com.nibbank.monitor.settings;

/**
 * Keys of the administrator-editable settings (table {@code app_settings}).
 * <p>
 * Each key is the configuration property it replaced, without the {@code nib.} prefix. Values are read through
 * {@link com.nibbank.monitor.service.SettingsService} at the moment they are used, so a change on the settings
 * page takes effect on the next evaluation, request or ingestion chunk — no restart.
 */
public final class SettingKeys {

    private SettingKeys() {
    }

    // --- alert rules -----------------------------------------------------------------------------
    public static final String ALERTS_LIVE_WINDOW_MINUTES = "alerts.live-window-minutes";
    public static final String ALERT_RULES_ENABLED = "alerts.rules.enabled";
    public static final String ALERT_RULES_BURST_THRESHOLD = "alerts.rules.burst-threshold";
    public static final String ALERT_RULES_WINDOW_SECONDS = "alerts.rules.window-seconds";
    public static final String ALERT_RULES_LATENCY_THRESHOLD_MS = "alerts.rules.latency-threshold-ms";
    public static final String ALERT_RULES_COOLDOWN_MINUTES = "alerts.rules.cooldown-minutes";
    public static final String ALERT_RULES_SILENCE_MINUTES = "alerts.rules.silence-minutes";
    public static final String ALERT_RULES_STUCK_FILE_MINUTES = "alerts.rules.stuck-file-minutes";

    // --- alert e-mail ----------------------------------------------------------------------------
    public static final String ALERT_EMAIL_ENABLED = "alerts.email.enabled";
    public static final String ALERT_EMAIL_AUTO_CRITICAL = "alerts.email.auto-dispatch-critical";
    public static final String ALERT_EMAIL_FROM = "alerts.email.from";
    public static final String ALERT_EMAIL_TO = "alerts.email.to";

    // --- transactions and nodes ------------------------------------------------------------------
    public static final String TRANSACTION_TIMEOUT_MINUTES = "transactions.timeout-minutes";
    public static final String NODE_RECOVERY_QUIET_MINUTES = "nodes.recovery-quiet-minutes";

    // --- ingestion -------------------------------------------------------------------------------
    public static final String INGESTION_CHUNK_SIZE = "ingestion.chunk-size";
    public static final String INGESTION_MAX_QUEUED_UPLOADS = "ingestion.max-queued-uploads";
    public static final String INGESTION_MIN_FREE_BYTES = "ingestion.min-free-bytes";
    public static final String INGESTION_MAX_LINE_BYTES = "ingestion.max-line-bytes";
    public static final String INGESTION_MAX_ENTRY_LINES = "ingestion.max-entry-lines";
    public static final String INGESTION_MAX_ENTRY_CHARS = "ingestion.max-entry-chars";
    public static final String INGESTION_STALE_RUNNING_MINUTES = "ingestion.stale-running-minutes";

    // --- folder watcher --------------------------------------------------------------------------
    public static final String WATCHER_STABLE_SCANS = "log.watcher.stable-scans";
    public static final String WATCHER_MIN_STABLE_MS = "log.watcher.min-stable-ms";
    public static final String WATCHER_MAX_DEPTH = "log.watcher.max-depth";
    public static final String WATCHER_MAX_FILE_BYTES = "log.watcher.max-file-bytes";
    public static final String WATCHER_GZIP_MAX_RATIO = "log.watcher.gzip-max-ratio";

    // --- logs and export -------------------------------------------------------------------------
    public static final String EXPORT_MAX_ROWS = "export.max-rows";
    public static final String LOGS_COUNT_CAP = "logs.count-cap";
    public static final String LOGS_QUERY_TIMEOUT_MS = "logs.query-timeout-ms";

    // --- sign-in and sessions --------------------------------------------------------------------
    public static final String LOGIN_MAX_ATTEMPTS_PER_USER = "security.login.max-attempts-per-user";
    public static final String LOGIN_MAX_ATTEMPTS_PER_IP = "security.login.max-attempts-per-ip";
    public static final String LOGIN_WINDOW_MINUTES = "security.login.window-minutes";
    public static final String LOGIN_LOCK_MINUTES = "security.login.lock-minutes";
    public static final String JWT_EXPIRATION_MS = "security.jwt.expiration-ms";

    // --- retention -------------------------------------------------------------------------------
    public static final String RETENTION_ENABLED = "retention.enabled";
    public static final String RETENTION_LOGS_DAYS = "retention.logs-days";
    public static final String RETENTION_TRACES_DAYS = "retention.traces-days";
    public static final String RETENTION_ALERTS_DAYS = "retention.alerts-days";
    public static final String RETENTION_ARCHIVE_DAYS = "retention.archive-days";
    public static final String RETENTION_BATCH_SIZE = "retention.batch-size";
    public static final String RETENTION_CRON = "retention.cron";
}
