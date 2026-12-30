package com.nibbank.monitor.controller.dto;

import com.nibbank.monitor.service.SettingsService;
import com.nibbank.monitor.settings.SettingDefinition;
import com.nibbank.monitor.settings.SettingType;

import java.time.LocalDateTime;

/**
 * API view of one administrator-editable setting: what it is, what it accepts and what it is now.
 * <p>
 * {@code common} and {@code hidden} say where the settings page shows it, and neither affects the value or how
 * the monitor uses it. {@code common} is a property of the parameter — one of the handful operations revisits —
 * and is the same for everyone; {@code hidden} is the calling administrator's own preference and says nothing
 * about anyone else's page.
 */
public record SettingDTO(
    String key,
    String label,
    String description,
    SettingType type,
    String value,
    String defaultValue,
    Long min,
    Long max,
    String unit,
    boolean common,
    boolean hidden,
    LocalDateTime updatedAt,
    String updatedBy) {

    public static SettingDTO from(SettingsService.Current current, boolean hidden) {
        SettingDefinition d = current.definition();
        SettingsService.Audit audit = current.audit();
        return new SettingDTO(d.key(), d.label(), d.description(), d.type(), current.value(), d.defaultValue(),
            d.min(), d.max(), d.unit(), d.common(), hidden,
            audit == null ? null : audit.updatedAt(),
            audit == null ? null : audit.updatedBy());
    }
}
