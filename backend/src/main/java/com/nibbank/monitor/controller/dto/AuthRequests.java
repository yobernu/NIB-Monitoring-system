package com.nibbank.monitor.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/** Request bodies for authentication, credential and PII-access endpoints. */
public final class AuthRequests {

    private AuthRequests() {
    }

    public record ChangePasswordRequest(
        @NotBlank(message = "Current password is required") @Size(max = 128, message = "Current password is too long") String currentPassword,
        @NotBlank(message = "New password is required") @Size(max = 128, message = "Password must be at most 128 characters long") String newPassword) {
    }

    public record ResetPasswordRequest(
        @NotBlank(message = "New password is required") @Size(max = 128, message = "Password must be at most 128 characters long") String newPassword) {
    }

    public record UnmaskRequest(
        @NotNull(message = "A business justification is required") String justification) {
    }

    public record UpdateProfileRequest(
        @NotBlank(message = "Full name is required") @Size(max = 100, message = "Full name must be at most 100 characters") String fullName,
        @NotBlank(message = "Email is required") @jakarta.validation.constraints.Email(message = "Invalid email format")
        @Size(max = 100, message = "Email must be at most 100 characters") String email,
        @Size(max = 100, message = "Department must be at most 100 characters") String department) {
    }

    public record RoleUpdateRequest(
        @Size(max = 255, message = "Description must be at most 255 characters") String description,
        @NotNull(message = "Field 'permissions' is required") @Size(max = 50, message = "Too many permissions") Set<String> permissions) {
    }

    /** Create / edit a monitored node. {@code name} is ignored on edit (immutable identifier). */
    public record ServerNodeRequest(
        @jakarta.validation.constraints.Pattern(regexp = "^[a-z0-9][a-z0-9-]{2,63}$",
            message = "Node name must be 3-64 lowercase letters, digits or '-' and start with a letter or digit") String name,
        @NotBlank(message = "Display name is required") @Size(max = 150, message = "Display name must be at most 150 characters") String displayName,
        @NotBlank(message = "IP address or hostname is required") @Size(max = 45, message = "IP address or hostname must be at most 45 characters") String ipAddress,
        @NotBlank(message = "Environment is required") String environment,
        @NotBlank(message = "Server type is required") String serverType,
        @NotBlank(message = "Log format is required") String logFormat,
        @Size(max = 255, message = "Description must be at most 255 characters") String description,
        // ---- ingestion profile (optional) ----
        @jakarta.validation.constraints.Min(value = 1, message = "pipelineOrder must be between 1 and 99")
        @jakarta.validation.constraints.Max(value = 99, message = "pipelineOrder must be between 1 and 99") Integer pipelineOrder,
        Boolean terminalHop,
        @jakarta.validation.constraints.Pattern(regexp = "^[A-Z0-9_]{2,50}$",
            message = "channel must be 2-50 upper-case letters, digits or '_'") String channel,
        @Size(max = 255, message = "fileNamePatterns must be at most 255 characters") String fileNamePatterns,
        @Size(max = 64, message = "timeZone must be at most 64 characters") String timeZone,
        String minLevel,
        @jakarta.validation.constraints.Min(value = 1, message = "expectedIntervalMinutes must be between 1 and 10080")
        @jakarta.validation.constraints.Max(value = 10080, message = "expectedIntervalMinutes must be between 1 and 10080") Integer expectedIntervalMinutes) {
    }

    public record MetricsRequest(
        @jakarta.validation.constraints.DecimalMin(value = "0", message = "cpuPercent must be between 0 and 100")
        @jakarta.validation.constraints.DecimalMax(value = "100", message = "cpuPercent must be between 0 and 100") Double cpuPercent,
        @jakarta.validation.constraints.DecimalMin(value = "0", message = "memoryPercent must be between 0 and 100")
        @jakarta.validation.constraints.DecimalMax(value = "100", message = "memoryPercent must be between 0 and 100") Double memoryPercent,
        @jakarta.validation.constraints.DecimalMin(value = "0", message = "diskPercent must be between 0 and 100")
        @jakarta.validation.constraints.DecimalMax(value = "100", message = "diskPercent must be between 0 and 100") Double diskPercent) {
    }

    public record RolesRequest(
        @NotNull(message = "Field 'roles' is required") @Size(min = 1, max = 10, message = "Provide between 1 and 10 roles") Set<String> roles) {
    }
}
