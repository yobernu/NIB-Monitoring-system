package com.nibbank.monitor.settings;

/** Sections of the settings page, in display order. */
public enum SettingGroup {
    ALERT_RULES("Alert rules", "Thresholds the scheduled rule evaluation uses to raise alerts."),
    ALERT_EMAIL("Alert e-mail", "Where alert notifications are sent. The SMTP host and credentials stay in the deployment configuration."),
    TRANSACTIONS("Transactions & nodes", "When a transaction is given up on, and when a node recovers by itself."),
    INGESTION("Ingestion", "Limits of the ingestion pipeline: batch sizes, queue depth and the disk-space floor."),
    WATCHER("Folder watcher", "How delivered files are judged complete and what the watcher accepts. The watched directories themselves are a deployment setting."),
    LOGS("Logs & export", "Bounds for the Logs page and CSV export, so one search can never run away with the database."),
    SECURITY("Sign-in & sessions", "Brute-force lockout and how long an issued token stays valid."),
    RETENTION("Data retention", "How long monitoring data is kept. The audit ledger, incidents and accounts are never purged.");

    private final String label;
    private final String description;

    SettingGroup(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }
}
