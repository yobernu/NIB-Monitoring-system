package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.CreateRoleRequest;
import com.nibbank.monitor.entity.Permission;
import com.nibbank.monitor.entity.Role;
import com.nibbank.monitor.repository.PermissionRepository;
import com.nibbank.monitor.repository.RoleRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/** Dynamic RBAC role administration — ROLE_ADMIN only. */
@RestController
@RequestMapping("/api/roles")
@org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Role-Based Access Control", description = "Dynamic RBAC role authoring, permission catalog introspection, and permission assignments.")
public class RoleController {

    /** Roles seeded by the platform; they can be edited (except ROLE_ADMIN's permissions) but never deleted. */
    static final Set<String> BUILT_IN_ROLES = Set.of("ROLE_ADMIN", "ROLE_OPERATOR", "ROLE_AUDITOR", "ROLE_SUPPORT");
    private static final org.slf4j.Logger securityAudit = org.slf4j.LoggerFactory.getLogger("SECURITY_AUDIT");

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final com.nibbank.monitor.repository.UserRepository userRepository;

    public RoleController(RoleRepository roleRepository,
                          PermissionRepository permissionRepository,
                          com.nibbank.monitor.repository.UserRepository userRepository) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
    }

    @Operation(summary = "List all RBAC roles", description = "Retrieves all dynamic and built-in security roles with their assigned granular permissions.")
    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<List<Map<String, Object>>> getAllRoles() {
        List<Role> roles = roleRepository.findAll();
        List<Map<String, Object>> response = roles.stream().map(r -> {
            Map<String, Object> map = new HashMap<>();
            map.put("id", r.getId());
            map.put("name", r.getName());
            map.put("description", r.getDescription());
            map.put("permissions", r.getPermissions() != null
                ? r.getPermissions().stream().map(Permission::getName).collect(Collectors.toList())
                : List.of());
            map.put("builtIn", BUILT_IN_ROLES.contains(r.getName()));
            return map;
        }).collect(Collectors.toList());

        return ResponseEntity.ok(response);
    }

    @Operation(summary = "List all system permissions", description = "Returns the master catalog of permissions (LOGS_VIEW, LOGS_EXPORT, SERVERS_MANAGE, PII_DECRYPT, ALERTS_MANAGE, CHAT_ACCESS).")
    @GetMapping("/permissions")
    public ResponseEntity<List<Permission>> getAllPermissions() {
        return ResponseEntity.ok(permissionRepository.findAll());
    }

    @Operation(summary = "Create custom RBAC role", description = "Creates a new dynamic role and attaches selected permissions.")
    @PostMapping
    @Transactional
    public ResponseEntity<?> createRole(@Valid @RequestBody CreateRoleRequest request,
                                        org.springframework.security.core.Authentication authentication) {
        String rawName = request.getName().trim().toUpperCase(java.util.Locale.ROOT);
        String roleName = rawName.startsWith("ROLE_") ? rawName : "ROLE_" + rawName;
        if (!roleName.matches("^ROLE_[A-Z0-9_]{2,45}$")) {
            throw com.nibbank.monitor.exception.ApiException.badRequest(
                "Role name may contain only letters, digits and '_' (2-45 characters after the ROLE_ prefix)");
        }
        if (request.getDescription() != null && request.getDescription().length() > 255) {
            throw com.nibbank.monitor.exception.ApiException.badRequest("Description must be at most 255 characters");
        }

        if (roleRepository.existsByName(roleName)) {
            throw com.nibbank.monitor.exception.ApiException.badRequest("Role already exists: " + roleName);
        }

        Role role = new Role();
        role.setId(null);
        role.setName(roleName);
        role.setDescription(request.getDescription() != null && !request.getDescription().isBlank()
            ? request.getDescription().trim()
            : "Custom dynamic role for " + roleName);

        Set<Permission> resolvedPermissions = new HashSet<>();
        Set<Object> requested = request.getAllRequestedPermissions();

        if (requested != null && !requested.isEmpty()) {
            for (Object pObj : requested) {
                if (pObj == null) continue;
                String pStr = pObj.toString().trim();
                if (pStr.isEmpty()) continue;

                // Try lookup by numeric ID first
                java.util.Optional<Permission> found;
                try {
                    found = permissionRepository.findById(Long.parseLong(pStr));
                } catch (NumberFormatException ignored) {
                    found = permissionRepository.findByName(pStr.toUpperCase(java.util.Locale.ROOT));
                }
                resolvedPermissions.add(found.orElseThrow(() ->
                    com.nibbank.monitor.exception.ApiException.badRequest("Unknown permission: "
                        + com.nibbank.monitor.util.LogSanitizer.clean(pStr))));
            }
        }

        role.setPermissions(resolvedPermissions);
        Role saved = roleRepository.saveAndFlush(role);
        securityAudit.info("ROLE_CREATED by={} role={} permissions={}", authentication.getName(), saved.getName(),
            new TreeSet<>(saved.getPermissions().stream().map(Permission::getName).toList()));

        Map<String, Object> response = new HashMap<>();
        response.put("id", saved.getId());
        response.put("name", saved.getName());
        response.put("description", saved.getDescription());
        response.put("permissions", saved.getPermissions().stream()
            .map(Permission::getName)
            .collect(Collectors.toList()));

        return ResponseEntity.ok(response);
    }

    @Operation(summary = "Update role permissions", description = "Updates description and attached permissions for an existing role (ROLE_ADMIN permissions are immutable).")
    @PutMapping("/{id}")
    @Transactional
    public ResponseEntity<Map<String, Object>> updateRole(@PathVariable Long id,
                                                          @Valid @RequestBody com.nibbank.monitor.controller.dto.AuthRequests.RoleUpdateRequest request,
                                                          org.springframework.security.core.Authentication authentication) {
        Role role = roleRepository.findById(id)
            .orElseThrow(() -> com.nibbank.monitor.exception.ApiException.notFound("Role not found"));
        Set<Permission> permissions = new HashSet<>();
        for (String name : request.permissions()) {
            String key = name == null ? "" : name.trim().toUpperCase(java.util.Locale.ROOT);
            permissions.add(permissionRepository.findByName(key).orElseThrow(() ->
                com.nibbank.monitor.exception.ApiException.badRequest("Unknown permission: " + com.nibbank.monitor.util.LogSanitizer.clean(key))));
        }
        Set<String> current = role.getPermissions().stream().map(Permission::getName).collect(Collectors.toSet());
        Set<String> requested = permissions.stream().map(Permission::getName).collect(Collectors.toSet());
        if ("ROLE_ADMIN".equals(role.getName()) && !current.equals(requested)) {
            throw com.nibbank.monitor.exception.ApiException.badRequest("The permissions of ROLE_ADMIN cannot be changed");
        }
        if (request.description() != null && !request.description().isBlank()) {
            role.setDescription(request.description().trim());
        }
        role.setPermissions(permissions);
        Role saved = roleRepository.saveAndFlush(role);
        securityAudit.info("ROLE_UPDATED by={} role={} permissions={}", authentication.getName(), saved.getName(), new TreeSet<>(requested));
        return ResponseEntity.ok(toMap(saved));
    }

    @Operation(summary = "Delete custom role", description = "Deletes a custom role (built-in roles and roles currently assigned to staff cannot be deleted).")
    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> deleteRole(@PathVariable Long id, org.springframework.security.core.Authentication authentication) {
        Role role = roleRepository.findById(id)
            .orElseThrow(() -> com.nibbank.monitor.exception.ApiException.notFound("Role not found"));
        if (BUILT_IN_ROLES.contains(role.getName())) {
            throw com.nibbank.monitor.exception.ApiException.badRequest("Built-in role " + role.getName() + " cannot be deleted");
        }
        long holders = userRepository.countUsersWithRoleId(role.getId());
        if (holders > 0) {
            throw com.nibbank.monitor.exception.ApiException.conflict(
                "Role " + role.getName() + " is still assigned to " + holders + " user(s); reassign them first");
        }
        roleRepository.delete(role);
        securityAudit.info("ROLE_DELETED by={} role={}", authentication.getName(), role.getName());
        return ResponseEntity.noContent().build();
    }

    private static Map<String, Object> toMap(Role r) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", r.getId());
        map.put("name", r.getName());
        map.put("description", r.getDescription());
        map.put("builtIn", BUILT_IN_ROLES.contains(r.getName()));
        map.put("permissions", r.getPermissions() == null ? List.of()
            : r.getPermissions().stream().map(Permission::getName).sorted().collect(Collectors.toList()));
        return map;
    }
}
