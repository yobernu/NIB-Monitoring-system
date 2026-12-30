package com.nibbank.monitor.settings;

import com.nibbank.monitor.exception.ApiException;
import org.springframework.scheduling.support.CronExpression;

import java.util.Arrays;
import java.util.regex.Pattern;

/**
 * One administrator-editable parameter: its identity, how it is shown, and what a valid value is.
 * <p>
 * The key is the former configuration property without the {@code nib.} prefix, so {@link #propertyName()}
 * still names the property a deployment may set <b>before the first start</b> to seed a different value
 * ({@link com.nibbank.monitor.service.SettingsService} seeds from the environment, then the database owns it).
 *
 * @param key          stable identifier, e.g. {@code alerts.rules.burst-threshold}
 * @param group        {@link SettingGroup} this setting is shown under
 * @param label        short label for the settings page
 * @param description  one sentence explaining the effect of the value
 * @param type         value domain (parsing and validation)
 * @param defaultValue value used when neither the database nor the environment supplies one
 * @param min          lowest accepted number (INTEGER / LONG), or {@code null}
 * @param max          highest accepted number (INTEGER / LONG), or {@code null}
 * @param unit         unit shown next to the field ("minutes", "ms", "rows", …), or {@code null}
 * @param common       shown in the settings page's <b>Common</b> view: a parameter operations actually tunes,
 *                     as opposed to one that is set once at commissioning and then left alone
 */
public record SettingDefinition(String key, SettingGroup group, String label, String description, SettingType type,
                                String defaultValue, Long min, Long max, String unit, boolean common) {

    /** Longest value the {@code app_settings.setting_value} column takes. */
    public static final int MAX_VALUE_LENGTH = 500;

    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    public static SettingDefinition flag(String key, SettingGroup group, String label, String description, boolean defaultValue) {
        return new SettingDefinition(key, group, label, description, SettingType.BOOLEAN, Boolean.toString(defaultValue), null, null, null, false);
    }

    public static SettingDefinition number(String key, SettingGroup group, String label, String description,
                                           long defaultValue, long min, long max, String unit) {
        SettingType type = defaultValue > Integer.MAX_VALUE || max > Integer.MAX_VALUE ? SettingType.LONG : SettingType.INTEGER;
        return new SettingDefinition(key, group, label, description, type, Long.toString(defaultValue), min, max, unit, false);
    }

    public static SettingDefinition text(String key, SettingGroup group, String label, String description,
                                         SettingType type, String defaultValue) {
        return new SettingDefinition(key, group, label, description, type, defaultValue, null, null, null, false);
    }

    /**
     * The same definition, marked as one of the parameters the settings page shows in its <b>Common</b> view.
     * <p>
     * "Common" is a property of the parameter, not of the person looking at it: it is the handful operations
     * revisits — alert thresholds, who is e-mailed, how long data is kept — while the rest are commissioning
     * values. An administrator who wants a different page hides what they do not want (per administrator,
     * {@link com.nibbank.monitor.service.SettingVisibilityService}); this flag decides only what the page opens on.
     */
    public SettingDefinition asCommon() {
        return new SettingDefinition(key, group, label, description, type, defaultValue, min, max, unit, true);
    }

    /** The configuration property this setting replaced; still read once, to seed an empty database. */
    public String propertyName() {
        return "nib." + key;
    }

    /**
     * Validates and normalises a submitted value.
     *
     * @throws ApiException 400 with a message naming this setting when the value is not acceptable
     */
    public String normalise(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty() && type != SettingType.TEXT) {
            throw bad("a value is required");
        }
        return switch (type) {
            case BOOLEAN -> {
                if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
                    throw bad("must be true or false");
                }
                yield value.toLowerCase();
            }
            case INTEGER, LONG -> {
                long parsed;
                try {
                    parsed = Long.parseLong(value);
                } catch (NumberFormatException e) {
                    throw bad("must be a whole number");
                }
                if (min != null && parsed < min) {
                    throw bad("must be at least " + min + (unit == null ? "" : " " + unit));
                }
                if (max != null && parsed > max) {
                    throw bad("must not be more than " + max + (unit == null ? "" : " " + unit));
                }
                yield Long.toString(parsed);
            }
            case EMAIL -> {
                if (!EMAIL.matcher(value).matches()) {
                    throw bad("must be an e-mail address");
                }
                yield value;
            }
            case EMAIL_LIST -> {
                String[] parts = value.split(",");
                for (String part : parts) {
                    if (!EMAIL.matcher(part.trim()).matches()) {
                        throw bad("must be one or more e-mail addresses separated by commas");
                    }
                }
                yield String.join(",", Arrays.stream(parts).map(String::trim).toList());
            }
            case CRON -> {
                if (!CronExpression.isValidExpression(value)) {
                    throw bad("must be a cron expression with six fields, e.g. 0 30 2 * * *");
                }
                yield value;
            }
            case TEXT -> {
                if (value.length() > MAX_VALUE_LENGTH) {
                    throw bad("must be at most " + MAX_VALUE_LENGTH + " characters");
                }
                yield value;
            }
        };
    }

    private ApiException bad(String problem) {
        return ApiException.badRequest(label + " (" + key + ") " + problem);
    }
}
