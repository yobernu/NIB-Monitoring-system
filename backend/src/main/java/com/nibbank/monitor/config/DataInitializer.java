package com.nibbank.monitor.config;

import com.nibbank.monitor.entity.Permission;
import com.nibbank.monitor.entity.Role;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.entity.SystemConfig;
import com.nibbank.monitor.entity.User;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.PermissionRepository;
import com.nibbank.monitor.repository.RoleRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.repository.SystemConfigRepository;
import com.nibbank.monitor.repository.UserRepository;
import com.nibbank.monitor.security.PasswordPolicy;
import com.nibbank.monitor.service.EncryptionService;
import com.nibbank.monitor.service.LogIngestionService;
import com.nibbank.monitor.service.SampleLogGeneratorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Idempotent start-up provisioning. It never deletes operational or audit data.
 * <ol>
 *   <li>Permissions, built-in roles and the four monitored server nodes.</li>
 *   <li>Accounts: demo personas (dev/test only) <em>or</em> a one-time bootstrap administrator from
 *       NIB_BOOTSTRAP_ADMIN_* when no account exists. Accounts still using the publicly documented demo
 *       passwords are forced to change password at next login.</li>
 *   <li>Encrypted SMTP secret (only when NIB_SMTP_PASSWORD is supplied).</li>
 *   <li>MySQL: append-only triggers on pii_audit_logs.</li>
 *   <li>Optional sample telemetry (dev only, only into an empty database).</li>
 * </ol>
 */
@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);
    private static final Logger securityAudit = LoggerFactory.getLogger("SECURITY_AUDIT");

    /**
     * Credentials published in earlier README/RAD revisions. Any account still using one of them is
     * treated as compromised and must change its password at next login.
     */
    private static final Map<String, String> PUBLISHED_DEMO_CREDENTIALS = Map.of(
        "tiruwork", "NibAdmin2026!",
        "admin", "NibAdmin2026!",
        "emeliya", "NibOperator2026!",
        "hilwa", "NibAuditor2026!",
        "taye", "NibSupport2026!"
    );

    private final PermissionRepository permissionRepository;
    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final ServerNodeRepository serverNodeRepository;
    private final PasswordEncoder passwordEncoder;
    private final SampleLogGeneratorService sampleLogGeneratorService;
    private final LogIngestionService logIngestionService;
    private final EncryptionService encryptionService;
    private final SystemConfigRepository systemConfigRepository;
    private final LogEntryRepository logEntryRepository;
    private final JdbcTemplate jdbcTemplate;
    private final BootstrapProperties bootstrap;
    private final String smtpPassword;
    private final String sampleLogDirectory;

    public DataInitializer(PermissionRepository permissionRepository,
                           RoleRepository roleRepository,
                           UserRepository userRepository,
                           ServerNodeRepository serverNodeRepository,
                           PasswordEncoder passwordEncoder,
                           SampleLogGeneratorService sampleLogGeneratorService,
                           LogIngestionService logIngestionService,
                           EncryptionService encryptionService,
                           SystemConfigRepository systemConfigRepository,
                           LogEntryRepository logEntryRepository,
                           JdbcTemplate jdbcTemplate,
                           BootstrapProperties bootstrap,
                           @Value("${nib.alerts.email.smtp-password:}") String smtpPassword,
                           @Value("${nib.log.ingestion.directory:./data/logs}") String sampleLogDirectory) {
        this.permissionRepository = permissionRepository;
        this.roleRepository = roleRepository;
        this.userRepository = userRepository;
        this.serverNodeRepository = serverNodeRepository;
        this.passwordEncoder = passwordEncoder;
        this.sampleLogGeneratorService = sampleLogGeneratorService;
        this.logIngestionService = logIngestionService;
        this.encryptionService = encryptionService;
        this.systemConfigRepository = systemConfigRepository;
        this.logEntryRepository = logEntryRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.bootstrap = bootstrap;
        this.smtpPassword = smtpPassword;
        this.sampleLogDirectory = sampleLogDirectory;
    }

    @Override
    public void run(String... args) {
        log.info("Initializing NiB Monitor baseline data...");
        boolean mysql = isMySql();
        if (mysql) {
            resynchronizeAutoIncrementSequences();
        }

        seedPermissionsAndRoles();
        seedServerNodes();
        if (bootstrap.isSeedDemoUsers()) {
            seedDemoUsers();
        } else {
            bootstrapAdministratorIfEmpty();
        }
        quarantinePublishedDemoCredentials();
        seedEncryptedConfigs();
        if (mysql) {
            installAuditImmutabilityTriggers();
        }

        if (bootstrap.isSeedSampleLogs() && logEntryRepository.count() == 0) {
            sampleLogGeneratorService.generateSampleLogFiles();
            logIngestionService.ingestDirectory(new File(sampleLogDirectory), false);
            log.info("Sample telemetry generated and ingested (development only).");
        }

        if (mysql) {
            resynchronizeAutoIncrementSequences();
        }
        log.info("NiB Monitor baseline data initialized ({} log records).", logEntryRepository.count());
    }

    // ------------------------------------------------------------------ accounts

    private void seedDemoUsers() {
        for (BootstrapProperties.DemoUser d : bootstrap.getDemoUsers()) {
            if (d.getUsername() == null || userRepository.existsByUsername(d.getUsername())) {
                continue;
            }
            Role role = roleRepository.findByName(d.getRole())
                .orElseThrow(() -> new IllegalStateException("Unknown role for demo user " + d.getUsername() + ": " + d.getRole()));
            User u = new User(d.getUsername(), passwordEncoder.encode(d.getPassword()), d.getFullName(), d.getEmail(), d.getDepartment());
            u.addRole(role);
            userRepository.save(u);
            log.info("Demo user '{}' created with {} (development only).", d.getUsername(), d.getRole());
        }
    }

    private void bootstrapAdministratorIfEmpty() {
        if (userRepository.count() > 0) {
            return;
        }
        BootstrapProperties.Admin admin = bootstrap.getAdmin();
        if (!admin.isConfigured()) {
            log.error("No user accounts exist and no bootstrap administrator is configured. "
                + "Set NIB_BOOTSTRAP_ADMIN_USERNAME, NIB_BOOTSTRAP_ADMIN_PASSWORD and NIB_BOOTSTRAP_ADMIN_EMAIL and restart.");
            return;
        }
        List<String> violations = PasswordPolicy.violations(admin.getPassword(), admin.getUsername());
        if (!violations.isEmpty()) {
            throw new IllegalStateException("NIB_BOOTSTRAP_ADMIN_PASSWORD does not meet the password policy: " + String.join("; ", violations));
        }
        Role adminRole = roleRepository.findByName("ROLE_ADMIN").orElseThrow();
        String email = admin.getEmail() == null || admin.getEmail().isBlank()
            ? admin.getUsername() + "@nibbank.et" : admin.getEmail().trim().toLowerCase(Locale.ROOT);
        User u = new User(admin.getUsername().trim(), passwordEncoder.encode(admin.getPassword()), admin.getFullName(), email, "Enterprise Security");
        u.addRole(adminRole);
        u.setPasswordChangeRequired(true);
        userRepository.save(u);
        securityAudit.warn("BOOTSTRAP_ADMIN_CREATED user={} (password change required at first login; remove NIB_BOOTSTRAP_ADMIN_PASSWORD from the environment)",
            u.getUsername());
    }

    private void quarantinePublishedDemoCredentials() {
        if (bootstrap.isSeedDemoUsers()) {
            return; // dev/test personas are expected to use them
        }
        PUBLISHED_DEMO_CREDENTIALS.forEach((username, publishedPassword) ->
            userRepository.findByUsername(username).ifPresent(user -> {
                if (!user.isPasswordChangeRequired() && passwordEncoder.matches(publishedPassword, user.getPassword())) {
                    user.setPasswordChangeRequired(true);
                    user.revokeIssuedTokens();
                    userRepository.save(user);
                    securityAudit.warn("DEFAULT_CREDENTIALS_QUARANTINED user={} — publicly documented password detected; "
                        + "password change forced at next login", username);
                }
            }));
    }

    // ------------------------------------------------------------------ RBAC & topology

    private void seedPermissionsAndRoles() {
        Permission pLogsView = getOrCreatePermission("LOGS_VIEW", "View server logs and transaction records");
        Permission pLogsExport = getOrCreatePermission("LOGS_EXPORT", "Export log datasets to CSV/JSON format");
        Permission pServersManage = getOrCreatePermission("SERVERS_MANAGE", "Manage server nodes, upload logs, inspect health");
        Permission pPiiDecrypt = getOrCreatePermission("PII_DECRYPT", "Unmask sensitive customer PII (audited) and review the PII audit ledger");
        Permission pAlertsManage = getOrCreatePermission("ALERTS_MANAGE", "View, acknowledge and escalate operational alerts and incidents");
        Permission pChatAccess = getOrCreatePermission("CHAT_ACCESS", "Access the operations assistant");

        createRoleIfMissing("ROLE_ADMIN", "Full Administrator with unrestricted access",
            Set.of(pLogsView, pLogsExport, pServersManage, pPiiDecrypt, pAlertsManage, pChatAccess));
        createRoleIfMissing("ROLE_OPERATOR", "NOC & Core Banking Operations Engineer",
            Set.of(pLogsView, pLogsExport, pServersManage, pAlertsManage, pChatAccess));
        createRoleIfMissing("ROLE_AUDITOR", "Compliance and Security Auditor", Set.of(pLogsView, pPiiDecrypt));
        createRoleIfMissing("ROLE_SUPPORT", "Customer Support and Monitoring Desk", Set.of(pLogsView, pChatAccess));
    }

    private void createRoleIfMissing(String name, String description, Set<Permission> permissions) {
        if (roleRepository.findByName(name).isEmpty()) {
            Role r = new Role(name, description);
            r.setPermissions(permissions);
            roleRepository.save(r);
        }
    }

    private Permission getOrCreatePermission(String name, String description) {
        return permissionRepository.findByName(name).orElseGet(() ->
            permissionRepository.save(new Permission(name, description)));
    }

    private void seedServerNodes() {
        createNodeIfMissing("nib-superapp-srv01", "Nib SuperApp API Gateway", "10.10.10.21", "PRODUCTION", "ONLINE",
            "CHANNEL_API", "PIPE_DELIMITED", "High-throughput mobile and internet banking customer API ingress");
        createNodeIfMissing("nib-wso2-esb01", "Nib WSO2 Enterprise Service Bus", "10.10.20.15", "PRODUCTION", "ONLINE",
            "ESB_MIDDLEWARE", "XML_BRACKETED", "Enterprise integration backbone mediating services and protocol conversions");
        createNodeIfMissing("nib-t24-core01", "Nib Temenos T24 Core Banking", "10.10.30.50", "PRODUCTION", "ONLINE",
            "CORE_BANKING", "STRUCTURED_TEXT", "Primary core banking ledger, account balances, and real-time transaction settlements");
        createNodeIfMissing("nib-ethswitch-gw01", "Nib EthSwitch IPS Gateway", "10.10.40.12", "PRODUCTION", "ONLINE",
            "PAYMENT_GATEWAY", "XML_BRACKETED", "National payment switch interoperability, P2P and instant interbank payments");
    }

    private void createNodeIfMissing(String name, String displayName, String ip, String env,
                                     String status, String type, String logFormat, String desc) {
        if (serverNodeRepository.findByName(name).isEmpty()) {
            serverNodeRepository.save(new ServerNode(name, displayName, ip, env, status, type, logFormat, desc));
            log.info("Server node '{}' registered.", name);
        }
    }

    // ------------------------------------------------------------------ secrets

    private void seedEncryptedConfigs() {
        if (smtpPassword == null || smtpPassword.isBlank()) {
            return;
        }
        SystemConfig config = systemConfigRepository.findByConfigKey("SMTP_PASSWORD").orElse(null);
        String encrypted = encryptionService.encrypt(smtpPassword);
        if (config == null) {
            systemConfigRepository.save(new SystemConfig("SMTP_PASSWORD", encrypted,
                "Enterprise e-mail relay SMTP password (AES-256-GCM encrypted)", true));
            log.info("Stored AES-256-GCM encrypted SMTP_PASSWORD.");
        } else if (!smtpPassword.equals(safeDecrypt(config.getEncryptedValue()))) {
            config.setEncryptedValue(encrypted);
            systemConfigRepository.save(config);
            log.info("Rotated AES-256-GCM encrypted SMTP_PASSWORD.");
        }
    }

    private String safeDecrypt(String value) {
        try {
            return encryptionService.decrypt(value);
        } catch (RuntimeException e) {
            return null; // e.g. stored under a previous master key
        }
    }

    // ------------------------------------------------------------------ MySQL specifics

    private boolean isMySql() {
        try {
            String product = jdbcTemplate.execute((ConnectionCallback<String>) c -> c.getMetaData().getDatabaseProductName());
            return product != null && product.toLowerCase(Locale.ROOT).contains("mysql");
        } catch (Exception e) {
            return false;
        }
    }

    /** Defence in depth for FR-4.4: the database itself rejects UPDATE/DELETE on the PII audit ledger. */
    private void installAuditImmutabilityTriggers() {
        String[][] triggers = {
            {"trg_pii_audit_no_update", "BEFORE UPDATE"},
            {"trg_pii_audit_no_delete", "BEFORE DELETE"}
        };
        for (String[] t : triggers) {
            try {
                Integer exists = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA = DATABASE() AND TRIGGER_NAME = ?",
                    Integer.class, t[0]);
                if (exists != null && exists > 0) {
                    continue;
                }
                jdbcTemplate.execute("CREATE TRIGGER " + t[0] + " " + t[1] + " ON pii_audit_logs FOR EACH ROW "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'pii_audit_logs is append-only'");
                log.info("Installed audit immutability trigger {}", t[0]);
            } catch (Exception e) {
                log.warn("Could not install audit immutability trigger {} (grant TRIGGER privilege or install it manually "
                    + "from db/mysql/pii-audit-immutability.sql): {}", t[0], e.getMessage());
            }
        }
    }

    private void resynchronizeAutoIncrementSequences() {
        String[] tables = {
            "logs", "transaction_traces", "transaction_hops", "alerts",
            "servers", "users", "roles", "permissions", "pii_audit_logs", "system_configs"
        };
        for (String table : tables) {
            try {
                Long maxId = jdbcTemplate.queryForObject("SELECT COALESCE(MAX(id), 0) FROM " + table, Long.class);
                if (maxId != null && maxId > 0) {
                    jdbcTemplate.execute("ALTER TABLE " + table + " AUTO_INCREMENT = " + (maxId + 1));
                }
            } catch (Exception e) {
                log.debug("Auto-increment resync skipped for {}: {}", table, e.getMessage());
            }
        }
    }
}
