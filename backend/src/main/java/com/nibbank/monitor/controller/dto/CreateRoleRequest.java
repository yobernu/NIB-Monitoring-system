package com.nibbank.monitor.controller.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.HashSet;
import java.util.Set;

public class CreateRoleRequest {

    @NotBlank(message = "Role name is required")
    private String name;

    private String description;

    private Set<Object> permissions = new HashSet<>();

    private Set<Object> permissionIds = new HashSet<>();

    public CreateRoleRequest() {
    }

    public CreateRoleRequest(String name, String description, Set<Object> permissions) {
        this.name = name;
        this.description = description;
        this.permissions = permissions;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Set<Object> getPermissions() {
        return permissions;
    }

    public void setPermissions(Set<Object> permissions) {
        this.permissions = permissions;
    }

    public Set<Object> getPermissionIds() {
        return permissionIds;
    }

    public void setPermissionIds(Set<Object> permissionIds) {
        this.permissionIds = permissionIds;
    }

    public Set<Object> getAllRequestedPermissions() {
        Set<Object> all = new HashSet<>();
        if (permissions != null) all.addAll(permissions);
        if (permissionIds != null) all.addAll(permissionIds);
        return all;
    }
}
