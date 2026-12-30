package com.nibbank.monitor.settings;

import com.nibbank.monitor.exception.ApiException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.nibbank.monitor.settings.SettingDefinition.flag;
import static com.nibbank.monitor.settings.SettingDefinition.number;
import static com.nibbank.monitor.settings.SettingDefinition.text;
import static com.nibbank.monitor.settings.SettingKeys.*;

/**
 * Every parameter an administrator may change at run time, with its default and its accepted range.
 * <p>
 * This catalogue is the single source of truth: the settings page is rendered from it, submitted values are
 * validated against it, and an empty database is seeded from it. The defaults are the values these parameters
 * had in {@code application.yml} before they moved into the database, so a fresh installation behaves exactly
 * as before.
 * <p>
 * Parameters that are <b>not</b> here stay in the deployment configuration on purpose: secrets (database
 * credentials, the JWT and AES keys, the SMTP password), identity of the host (port, context path, CORS,
 * directories, time zone) and anything that is fixed when the process starts (thread-pool sizes, scheduler
 * cadences, the cache TTL).
 */
public final class SettingsCatalog {

    private static final List<SettingDefinition> DECLARED = List.of(
        // --- alert rules -------------------------------------------------------------------------
        flag(ALERT_RULES_ENABLED, SettingGroup.ALERT_RULES, "Evaluate alert rules",
            "Run the scheduled burst, latency, node-status, silence and delivery rules. Live ERROR and CRITICAL "
                + "entries still alert when this is off.", true),
        number(ALERTS_LIVE_WINDOW_MINUTES, SettingGroup.ALERT_RULES, "Live window",
            "An entry is \"live\" — and alerts on its own — when it is newer than this window plus the node's expected "
                + "delivery interval. Older entries are summarised once per file. 0 treats every entry as live.",
            15, 0, 1440, "minutes"),
        number(ALERT_RULES_BURST_THRESHOLD, SettingGroup.ALERT_RULES, "Error burst threshold",
            "More ERROR or CRITICAL lines than this from one node inside the burst window raises a BURST alert.",
            5, 1, 10_000, "entries"),
        number(ALERT_RULES_WINDOW_SECONDS, SettingGroup.ALERT_RULES, "Error burst window",
            "The period the burst threshold is counted over.", 60, 10, 3600, "seconds"),
        number(ALERT_RULES_LATENCY_THRESHOLD_MS, SettingGroup.ALERT_RULES, "Slow transaction threshold",
            "End-to-end transaction latency above this raises a LATENCY alert; twice this raises it as CRITICAL.",
            3500, 100, 600_000, "ms"),
        number(ALERT_RULES_COOLDOWN_MINUTES, SettingGroup.ALERT_RULES, "Alert cooldown",
            "Smallest gap between two alerts with the same rule key, so an ongoing problem produces one alert "
                + "instead of a flood. It is also how far back the latency rule looks, so shortening it narrows "
                + "which transactions that rule examines.", 15, 0, 1440, "minutes"),
        number(ALERT_RULES_SILENCE_MINUTES, SettingGroup.ALERT_RULES, "Node silence threshold",
            "Raise an alert when nothing at all has arrived from a node for this long. 0 disables the rule; nodes "
                + "with an expected delivery interval are checked against that interval anyway.", 0, 0, 10_080, "minutes"),
        number(ALERT_RULES_STUCK_FILE_MINUTES, SettingGroup.ALERT_RULES, "Stuck delivery threshold",
            "A delivered file that cannot be moved, or that keeps changing for this long, raises a STUCK_FILE alert.",
            30, 1, 1440, "minutes"),

        // --- alert e-mail ------------------------------------------------------------------------
        flag(ALERT_EMAIL_ENABLED, SettingGroup.ALERT_EMAIL, "Send alert e-mail",
            "Allow alerts to be e-mailed through the bank's SMTP relay. With this off, dispatching an alert is refused "
                + "and reported as not sent.", false),
        flag(ALERT_EMAIL_AUTO_CRITICAL, SettingGroup.ALERT_EMAIL, "E-mail CRITICAL alerts automatically",
            "Dispatch an e-mail as soon as a rule raises a CRITICAL alert, without an operator pressing send.", false),
        text(ALERT_EMAIL_FROM, SettingGroup.ALERT_EMAIL, "Sender address",
            "The From address of alert e-mail. The relay must accept it.", SettingType.EMAIL, "alerts@nibbank.et"),
        text(ALERT_EMAIL_TO, SettingGroup.ALERT_EMAIL, "Recipients",
            "Who receives alert e-mail. Several addresses are separated by commas.",
            SettingType.EMAIL_LIST, "operations@nibbank.et"),

        // --- transactions and nodes --------------------------------------------------------------
        number(TRANSACTION_TIMEOUT_MINUTES, SettingGroup.TRANSACTIONS, "Transaction time-out",
            "A transaction that is still IN_PROGRESS with nothing new for this long becomes TIMED_OUT. It is reversible: "
                + "later hops re-evaluate it. 0 never times a transaction out. Shortening it re-checks the transactions "
                + "already in progress within the minute, so a backlog can be marked timed out at once, with one alert "
                + "per node; raising it again does not undo those marks.", 15, 0, 1440, "minutes"),
        number(NODE_RECOVERY_QUIET_MINUTES, SettingGroup.TRANSACTIONS, "Node auto-recovery",
            "A node degraded automatically by a live CRITICAL entry returns to ONLINE after this quiet period. A status "
                + "set by an operator is never overridden. 0 disables auto-recovery.", 30, 0, 1440, "minutes"),

        // --- ingestion ---------------------------------------------------------------------------
        number(INGESTION_CHUNK_SIZE, SettingGroup.INGESTION, "Entries per transaction",
            "How many log entries are written — with their correlation and the job's resume point — in one database "
                + "transaction. Larger is faster but holds locks longer.", 500, 50, 5000, "entries"),
        number(INGESTION_MAX_QUEUED_UPLOADS, SettingGroup.INGESTION, "Upload queue depth",
            "Uploads waiting to be ingested. A further upload is refused with 503 until the queue drains.",
            20, 1, 500, "files"),
        number(INGESTION_MIN_FREE_BYTES, SettingGroup.INGESTION, "Low-disk floor",
            "Free space below which a watch folder or the upload spool raises a DISK_LOW alert and health reports a problem.",
            2_147_483_648L, 104_857_600L, 1_099_511_627_776L, "bytes"),
        number(INGESTION_MAX_LINE_BYTES, SettingGroup.INGESTION, "Longest log line",
            "A single line longer than this is cut; the rest of the line is skipped.",
            1_048_576, 4096, 67_108_864L, "bytes"),
        number(INGESTION_MAX_ENTRY_LINES, SettingGroup.INGESTION, "Longest multi-line entry",
            "How many lines one log entry (a message with its stack trace) may span.", 1000, 1, 100_000, "lines"),
        number(INGESTION_MAX_ENTRY_CHARS, SettingGroup.INGESTION, "Largest entry",
            "Characters kept of one assembled entry before it is clipped.", 262_144, 1024, 16_777_216L, "characters"),
        number(INGESTION_STALE_RUNNING_MINUTES, SettingGroup.INGESTION, "Crashed job grace period",
            "A job left RUNNING by a crash is re-queued after this long and resumes at its last committed entry.",
            10, 1, 1440, "minutes"),

        // --- folder watcher ----------------------------------------------------------------------
        number(WATCHER_STABLE_SCANS, SettingGroup.WATCHER, "Stable scans",
            "A delivered file is taken only once its size and modification time are unchanged over this many scans.",
            2, 1, 20, "scans"),
        number(WATCHER_MIN_STABLE_MS, SettingGroup.WATCHER, "Minimum stable time",
            "Those scans must also span at least this long, so a slow copy is never taken half-written.",
            5000, 0, 600_000, "ms"),
        number(WATCHER_MAX_DEPTH, SettingGroup.WATCHER, "Folder depth",
            "How many folder levels below a node's folder are searched for files.", 4, 1, 10, "levels"),
        number(WATCHER_MAX_FILE_BYTES, SettingGroup.WATCHER, "Largest delivered file",
            "Files above this size are rejected; for a .gz file the decompressed size is measured against it too.",
            5_368_709_120L, 1_048_576L, 1_099_511_627_776L, "bytes"),
        number(WATCHER_GZIP_MAX_RATIO, SettingGroup.WATCHER, "Maximum gzip ratio",
            "A .gz file that expands by more than this factor is rejected as a decompression bomb.",
            200, 2, 10_000, "×"),

        // --- logs and export ---------------------------------------------------------------------
        number(EXPORT_MAX_ROWS, SettingGroup.LOGS, "Export row limit",
            "Most rows one CSV export writes. The export stops there and says so.", 10_000, 100, 1_000_000, "rows"),
        number(LOGS_COUNT_CAP, SettingGroup.LOGS, "Exact count cap",
            "Totals on the Logs page are exact up to this many rows and reported as a lower bound beyond it.",
            10_000, 1, 1_000_000, "rows"),
        number(LOGS_QUERY_TIMEOUT_MS, SettingGroup.LOGS, "Search time-out",
            "Statement time-out for one page of logs. An over-broad search is refused with 422 instead of holding "
                + "the database.", 10_000, 1000, 120_000, "ms"),

        // --- sign-in and sessions ------------------------------------------------------------------
        number(LOGIN_MAX_ATTEMPTS_PER_USER, SettingGroup.SECURITY, "Failed sign-ins per account",
            "Failures inside the window before the username is locked out.", 5, 1, 100, "attempts"),
        number(LOGIN_MAX_ATTEMPTS_PER_IP, SettingGroup.SECURITY, "Failed sign-ins per address",
            "Failures from one client address inside the window before it is throttled; this catches password spraying "
                + "across many usernames. Staff who reach the monitor through one address — a branch behind a single "
                + "gateway — share this budget, and while it is throttled nobody on that address can sign in, "
                + "administrators included.", 50, 1, 1_000_000, "attempts"),
        number(LOGIN_WINDOW_MINUTES, SettingGroup.SECURITY, "Lockout window",
            "The period failed sign-ins are counted over.", 15, 1, 1440, "minutes"),
        number(LOGIN_LOCK_MINUTES, SettingGroup.SECURITY, "Lockout duration",
            "How long a locked-out username or address stays locked, counted from the last failure. An administrator "
                + "can end it sooner from Staff: Unlock for one account, Clear lockouts for an address.", 15, 1, 1440, "minutes"),
        number(JWT_EXPIRATION_MS, SettingGroup.SECURITY, "Session length",
            "How long a token issued at sign-in stays valid. Tokens already issued keep their own expiry.",
            86_400_000L, 300_000L, 604_800_000L, "ms"),

        // --- retention ---------------------------------------------------------------------------
        flag(RETENTION_ENABLED, SettingGroup.RETENTION, "Delete data on a schedule",
            "Opt in to the retention policy. With this off nothing is ever deleted, automatically or on demand. "
                + "Shortening a period below deletes the data it now excludes on the next run, for good: only the "
                + "nightly backup can bring it back.", false),
        number(RETENTION_LOGS_DAYS, SettingGroup.RETENTION, "Keep log entries",
            "Log entries older than this are deleted, with the finished ingestion jobs whose files are already gone.",
            180, 1, 3650, "days"),
        number(RETENTION_TRACES_DAYS, SettingGroup.RETENTION, "Keep transactions",
            "Transactions that started longer ago than this are deleted with their hops.", 180, 1, 3650, "days"),
        number(RETENTION_ALERTS_DAYS, SettingGroup.RETENTION, "Keep acknowledged alerts",
            "Acknowledged alerts that are not linked to an incident are deleted after this long.", 365, 1, 3650, "days"),
        number(RETENTION_ARCHIVE_DAYS, SettingGroup.RETENTION, "Keep archived files",
            "Archived copies of delivered files (processed/, rejected/, duplicates/) are deleted after this long. "
                + "failed/ is never purged.", 30, 1, 3650, "days"),
        number(RETENTION_BATCH_SIZE, SettingGroup.RETENTION, "Purge batch size",
            "Rows deleted per transaction, so a purge never blocks ingestion for long.", 5000, 100, 50_000, "rows"),
        text(RETENTION_CRON, SettingGroup.RETENTION, "Purge schedule",
            "When the automatic purge runs, as a six-field cron expression in server time. A change applies from the "
                + "run after the next one: the purge already scheduled keeps its old time.", SettingType.CRON, "0 30 2 * * *")
    );

    /**
     * The parameters the settings page opens on, in its <b>Common</b> view.
     * <p>
     * The test is whether operations comes back to it: an alert threshold that is tuned after a noisy week, who is
     * e-mailed, how long data is kept, how hard the sign-in lockout bites. Everything outside this set is a
     * commissioning value — chunk sizes, folder depth, gzip ratios, query time-outs — chosen once against the
     * bank's hardware and then left alone, and is one click away under <b>All</b>.
     * <p>
     * This decides only where the page starts. An administrator who wants a shorter page still hides individual
     * parameters, common ones included ({@link com.nibbank.monitor.service.SettingVisibilityService}).
     */
    private static final Set<String> COMMON = Set.of(
        ALERT_RULES_ENABLED,
        ALERTS_LIVE_WINDOW_MINUTES,
        ALERT_RULES_BURST_THRESHOLD,
        ALERT_RULES_LATENCY_THRESHOLD_MS,
        ALERT_RULES_COOLDOWN_MINUTES,
        ALERT_EMAIL_ENABLED,
        ALERT_EMAIL_AUTO_CRITICAL,
        ALERT_EMAIL_TO,
        TRANSACTION_TIMEOUT_MINUTES,
        NODE_RECOVERY_QUIET_MINUTES,
        INGESTION_MIN_FREE_BYTES,
        EXPORT_MAX_ROWS,
        LOGIN_MAX_ATTEMPTS_PER_USER,
        LOGIN_LOCK_MINUTES,
        JWT_EXPIRATION_MS,
        RETENTION_ENABLED,
        RETENTION_LOGS_DAYS);

    /** {@link #DECLARED} with the {@link #COMMON} ones marked, in the same order. */
    private static final List<SettingDefinition> DEFINITIONS =
        DECLARED.stream().map(d -> COMMON.contains(d.key()) ? d.asCommon() : d).toList();

    /**
     * Environment variables earlier releases used for a few of these parameters, where the name does not follow
     * from the property. They are still read once, to seed an empty database, so an existing deployment's
     * environment file keeps its values on the upgrade.
     */
    private static final Map<String, String> LEGACY_ENVIRONMENT_NAMES = Map.ofEntries(
        Map.entry(ALERTS_LIVE_WINDOW_MINUTES, "NIB_ALERT_LIVE_WINDOW_MINUTES"),
        Map.entry(ALERT_RULES_ENABLED, "NIB_ALERT_RULES_ENABLED"),
        Map.entry(ALERT_RULES_SILENCE_MINUTES, "NIB_ALERT_SILENCE_MINUTES"),
        Map.entry(ALERT_EMAIL_ENABLED, "NIB_ALERT_EMAIL_ENABLED"),
        Map.entry(ALERT_EMAIL_AUTO_CRITICAL, "NIB_ALERT_EMAIL_AUTO_CRITICAL"),
        Map.entry(ALERT_EMAIL_FROM, "NIB_ALERT_EMAIL_FROM"),
        Map.entry(ALERT_EMAIL_TO, "NIB_ALERT_EMAIL_TO"),
        Map.entry(INGESTION_MAX_QUEUED_UPLOADS, "NIB_INGESTION_MAX_QUEUED"),
        Map.entry(WATCHER_MAX_FILE_BYTES, "NIB_WATCHER_MAX_FILE_BYTES"),
        Map.entry(TRANSACTION_TIMEOUT_MINUTES, "NIB_TRANSACTION_TIMEOUT_MINUTES"),
        Map.entry(NODE_RECOVERY_QUIET_MINUTES, "NIB_NODE_RECOVERY_QUIET_MINUTES"));

    private static final Map<String, SettingDefinition> BY_KEY;

    static {
        Map<String, SettingDefinition> byKey = new LinkedHashMap<>();
        for (SettingDefinition d : DEFINITIONS) {
            if (byKey.put(d.key(), d) != null) {
                throw new IllegalStateException("duplicate setting key: " + d.key());
            }
        }
        BY_KEY = Map.copyOf(byKey);
    }

    private SettingsCatalog() {
    }

    /** Every definition, in display order. */
    public static List<SettingDefinition> definitions() {
        return DEFINITIONS;
    } 

    public static SettingDefinition get(String key) {
        SettingDefinition definition = BY_KEY.get(key);
        if (definition == null) {
            throw ApiException.badRequest("Unknown setting: " + key);
        }
        return definition;
    }

    public static boolean contains(String key) {
        return BY_KEY.containsKey(key);
    }

    /** Keys shown in the settings page's Common view. */
    public static Set<String> commonKeys() {
        return COMMON;
    }

    /** The environment variable an earlier release used for this setting, if it was not the property's own name. */
    public static String legacyEnvironmentName(String key) {
        return LEGACY_ENVIRONMENT_NAMES.get(key);
    }
}
