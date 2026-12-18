package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.SettingDTO;
import com.nibbank.monitor.controller.dto.SettingGroupDTO;
import com.nibbank.monitor.controller.dto.UpdateSettingsRequest;
import com.nibbank.monitor.service.SettingsService;
import com.nibbank.monitor.settings.SettingGroup;
import com.nibbank.monitor.settings.SettingsCatalog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Run-time configuration (administrators only). These are the operational parameters that used to be fixed in
 * {@code application.yml}: alert thresholds, ingestion limits, retention periods, sign-in lockout and so on.
 * A change takes effect without a restart and is written to the security audit log.
 * <p>
 * Secrets and host identity (credentials, keys, directories, ports) are deliberately not editable here.
 */
@RestController
@RequestMapping("/api/admin/settings")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "System Settings", description = "Read and change the run-time configuration of the monitor (ROLE_ADMIN).")
public class SettingsController {

    private final SettingsService settings;
    private final com.nibbank.monitor.service.ingestion.IngestionStatusService ingestionStatus;

    public SettingsController(SettingsService settings,
                              com.nibbank.monitor.service.ingestion.IngestionStatusService ingestionStatus) {
        this.settings = settings;
        this.ingestionStatus = ingestionStatus;
    }

    @Operation(summary = "Read all settings",
        description = "Every editable parameter grouped by section, with its current value, default and accepted range.")
    @GetMapping
    public ResponseEntity<Map<String, Object>> getSettings() {
        return ResponseEntity.ok(body());
    }

    @Operation(summary = "Change settings",
        description = "Validates and stores the submitted values as one change. Rejects an unknown key or a value "
            + "outside the parameter's range with 400, and changes nothing.")
    @PutMapping
    public ResponseEntity<Map<String, Object>> updateSettings(@Valid @RequestBody UpdateSettingsRequest request,
                                                              Authentication authentication) {
        List<String> changed = settings.update(request.getValues(), authentication.getName());
        Map<String, Object> body = body();
        body.put("changed", changed);
        return ResponseEntity.ok(body);
    }

    @Operation(summary = "Restore the defaults",
        description = "Sets every parameter back to the value it shipped with.")
    @PostMapping("/reset")
    public ResponseEntity<Map<String, Object>> resetSettings(Authentication authentication) {
        List<String> changed = settings.resetToDefaults(authentication.getName());
        Map<String, Object> body = body();
        body.put("changed", changed);
        return ResponseEntity.ok(body);
    }

    private Map<String, Object> body() {
        Map<SettingGroup, List<SettingDTO>> byGroup = new EnumMap<>(SettingGroup.class);
        for (SettingsService.Current current : settings.all()) {
            byGroup.computeIfAbsent(current.definition().group(), g -> new ArrayList<>()).add(SettingDTO.from(current));
        }
        List<SettingGroupDTO> groups = new ArrayList<>(byGroup.size());
        for (SettingGroup group : SettingGroup.values()) {
            List<SettingDTO> members = byGroup.get(group);
            if (members != null && !members.isEmpty()) {
                groups.add(new SettingGroupDTO(group.name(), group.label(), group.description(), members));
            }
        }
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("groups", groups);
        body.put("total", SettingsCatalog.definitions().size());
        body.put("context", context());
        return body;
    }

    /**
     * Facts the page needs to warn about a value before it is saved. {@code diskFreeBytes} is the smallest amount
     * of free space the monitor can see: a low-disk floor above it marks the node unhealthy at once, and
     * {@code /actuator/health} reports DOWN to the bank's monitoring system.
     */
    private Map<String, Object> context() {
        Long smallestFree = null;
        for (com.nibbank.monitor.service.ingestion.IngestionStatusService.Disk disk : ingestionStatus.disks()) {
            Long free = disk.freeBytes();
            if (free != null && (smallestFree == null || free < smallestFree)) {
                smallestFree = free;
            }
        }
        Map<String, Object> context = new java.util.LinkedHashMap<>();
        context.put("diskFreeBytes", smallestFree);
        return context;
    }
}
