package com.nibbank.monitor.controller.dto;

import java.util.Set;

public class UpdateRolesRequest {

    private Set<String> roles;

    public UpdateRolesRequest() {
    }

    public UpdateRolesRequest(Set<String> roles) {
        this.roles = roles;
    }

    public Set<String> getRoles() {
        return roles;
    }

    public void setRoles(Set<String> roles) {
        this.roles = roles;
    }
}
