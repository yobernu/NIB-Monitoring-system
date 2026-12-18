package com.nibbank.monitor.controller.dto;

import com.nibbank.monitor.service.SettingsService;
import com.nibbank.monitor.settings.SettingDefinition;
import com.nibbank.monitor.settings.SettingType;

import java.time.LocalDateTime;

/** API view of one administrator-editable setting: what it is, what it accepts and what it is now. */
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
    LocalDateTime updatedAt,
    String updatedBy) {

    public static SettingDTO from(SettingsService.Current current) {
        SettingDefinition d = current.definition();
        SettingsService.Audit audit = current.audit();
        return new SettingDTO(d.key(), d.label(), d.description(), d.type(), current.value(), d.defaultValue(),
            d.min(), d.max(), d.unit(),
            audit == null ? null : audit.updatedAt(),
            audit == null ? null : audit.updatedBy());
    }
}
