package com.nibbank.monitor.controller.dto;

import jakarta.validation.constraints.NotEmpty;

import java.util.Map;

/** Body of {@code PUT /api/admin/settings}: the settings to change, keyed by setting key. */
public class UpdateSettingsRequest {

    @NotEmpty(message = "At least one setting is required")
    private Map<String, String> values;

    public UpdateSettingsRequest() {
    }

    public UpdateSettingsRequest(Map<String, String> values) {
        this.values = values;
    }

    public Map<String, String> getValues() {
        return values;
    }

    public void setValues(Map<String, String> values) {
        this.values = values;
    }
}
