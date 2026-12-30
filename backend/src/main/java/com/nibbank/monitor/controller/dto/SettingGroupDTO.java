package com.nibbank.monitor.controller.dto;

import java.util.List;

/** One section of the settings page with the settings it holds, in display order. */
public record SettingGroupDTO(String id, String label, String description, List<SettingDTO> settings) {
}
