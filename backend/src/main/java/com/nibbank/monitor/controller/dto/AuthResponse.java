package com.nibbank.monitor.controller.dto;

import java.util.List;

public class AuthResponse {

    private String token;
    private String tokenType = "Bearer";
    private String username;
    private String fullName;
    private String email;
    private List<String> roles;
    private List<String> permissions;
    private boolean passwordChangeRequired;
    private java.util.Map<String, Object> features = java.util.Map.of();

    public AuthResponse() {
    }

    public AuthResponse(String token, String username, String fullName, String email,
                        List<String> roles, List<String> permissions) {
        this.token = token;
        this.username = username;
        this.fullName = fullName;
        this.email = email;
        this.roles = roles;
        this.permissions = permissions;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getTokenType() {
        return tokenType;
    }

    public void setTokenType(String tokenType) {
        this.tokenType = tokenType;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public List<String> getRoles() {
        return roles;
    }

    public void setRoles(List<String> roles) {
        this.roles = roles;
    }

    public List<String> getPermissions() {
        return permissions;
    }

    public void setPermissions(List<String> permissions) {
        this.permissions = permissions;
    }

    public boolean isPasswordChangeRequired() {
        return passwordChangeRequired;
    }

    public void setPasswordChangeRequired(boolean passwordChangeRequired) {
        this.passwordChangeRequired = passwordChangeRequired;
    }

    public java.util.Map<String, Object> getFeatures() {
        return features;
    }

    public void setFeatures(java.util.Map<String, Object> features) {
        this.features = features;
    }
}
