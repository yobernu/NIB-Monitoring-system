package com.nibbank.monitor.settings;

/** Value domain of a {@link SettingDefinition}; decides parsing, validation and the control the UI renders. */
public enum SettingType {
    /** "true" / "false" — rendered as a switch. */
    BOOLEAN,
    /** Whole number inside {@code min}..{@code max}. */
    INTEGER,
    /** Whole number inside {@code min}..{@code max}, stored as a long (byte sizes, milliseconds). */
    LONG,
    /** Free text, clipped to the column length. */
    TEXT,
    /** One e-mail address. */
    EMAIL,
    /** One or more e-mail addresses, comma-separated. */
    EMAIL_LIST,
    /** A six-field Spring cron expression. */
    CRON
}
