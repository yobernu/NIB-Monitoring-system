package com.nibbank.monitor.controller.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * Body of {@code PUT /api/admin/settings/hidden}: the complete set of parameters the calling administrator wants
 * kept off their settings page — not a delta, so sending what the page is showing is always correct and sending
 * it twice changes nothing the second time. An empty list shows every parameter again.
 */
public class UpdateHiddenSettingsRequest {

    @NotNull(message = "keys is required (send an empty list to show every setting)")
    private List<String> keys;

    public UpdateHiddenSettingsRequest() {
    }

    public UpdateHiddenSettingsRequest(List<String> keys) {
        this.keys = keys;
    }

    public List<String> getKeys() {
        return keys;
    }

    public void setKeys(List<String> keys) {
        this.keys = keys;
    }
}
