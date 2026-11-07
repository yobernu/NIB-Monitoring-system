package com.nibbank.monitor.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code nib.bootstrap.*} — first-start provisioning.
 * <ul>
 *   <li>{@code admin.*}: one-time administrator created only when the users table is empty
 *       (production path; credentials come from NIB_BOOTSTRAP_ADMIN_* environment variables and must be changed at first login).</li>
 *   <li>{@code demo-users}: persona accounts for dev/test only (refused in production by ProductionSafetyValidator).</li>
 * </ul>
 */
@Component
@ConfigurationProperties(prefix = "nib.bootstrap")
public class BootstrapProperties {

    private boolean seedDemoUsers = false;
    private boolean seedSampleLogs = false;
    private Admin admin = new Admin();
    private List<DemoUser> demoUsers = new ArrayList<>();

    public boolean isSeedDemoUsers() { return seedDemoUsers; }
    public void setSeedDemoUsers(boolean seedDemoUsers) { this.seedDemoUsers = seedDemoUsers; }
    public boolean isSeedSampleLogs() { return seedSampleLogs; }
    public void setSeedSampleLogs(boolean seedSampleLogs) { this.seedSampleLogs = seedSampleLogs; }
    public Admin getAdmin() { return admin; }
    public void setAdmin(Admin admin) { this.admin = admin; }
    public List<DemoUser> getDemoUsers() { return demoUsers; }
    public void setDemoUsers(List<DemoUser> demoUsers) { this.demoUsers = demoUsers; }

    public static class Admin {
        private String username = "";
        private String password = "";
        private String email = "";
        private String fullName = "System Administrator";

        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getFullName() { return fullName; }
        public void setFullName(String fullName) { this.fullName = fullName; }

        public boolean isConfigured() {
            return username != null && !username.isBlank() && password != null && !password.isBlank();
        }
    }

    public static class DemoUser {
        private String username;
        private String password;
        private String fullName;
        private String email;
        private String department;
        private String role;

        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public String getFullName() { return fullName; }
        public void setFullName(String fullName) { this.fullName = fullName; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getDepartment() { return department; }
        public void setDepartment(String department) { this.department = department; }
        public String getRole() { return role; }
        public void setRole(String role) { this.role = role; }
    }
}
