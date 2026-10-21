package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.CreateRoleRequest;
import com.nibbank.monitor.entity.Permission;
import com.nibbank.monitor.entity.Role;
import com.nibbank.monitor.repository.PermissionRepository;
import com.nibbank.monitor.repository.RoleRepository;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/roles")
public class RoleController {

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;

    public RoleController(RoleRepository roleRepository,
                          PermissionRepository permissionRepository) {
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
    }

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
            return map;
        }).collect(Collectors.toList());

        return ResponseEntity.ok(response);
    }

    @GetMapping("/permissions")
    public ResponseEntity<List<Permission>> getAllPermissions() {
        return ResponseEntity.ok(permissionRepository.findAll());
    }

    @PostMapping
    @Transactional
    public ResponseEntity<?> createRole(@Valid @RequestBody CreateRoleRequest request) {
        String rawName = request.getName().trim().toUpperCase();
        String roleName = rawName.startsWith("ROLE_") ? rawName : "ROLE_" + rawName;

        if (roleRepository.existsByName(roleName)) {
            return ResponseEntity.badRequest().body(Map.of("error", "Role already exists: " + roleName));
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
                try {
                    Long pId = Long.parseLong(pStr);
                    permissionRepository.findById(pId).ifPresent(resolvedPermissions::add);
                } catch (NumberFormatException ignored) {
                    // Try lookup by permission name
                    String pName = pStr.toUpperCase();
                    permissionRepository.findByName(pName).ifPresent(resolvedPermissions::add);
                }
            }
        }

        role.setPermissions(resolvedPermissions);
        Role saved = roleRepository.saveAndFlush(role);

        Map<String, Object> response = new HashMap<>();
        response.put("id", saved.getId());
        response.put("name", saved.getName());
        response.put("description", saved.getDescription());
        response.put("permissions", saved.getPermissions().stream()
            .map(Permission::getName)
            .collect(Collectors.toList()));

        return ResponseEntity.ok(response);
    }
}
