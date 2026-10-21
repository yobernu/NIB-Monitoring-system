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
import com.nibbank.monitor.repository.TransactionTraceRepository;
import com.nibbank.monitor.repository.UserRepository;
import com.nibbank.monitor.service.EncryptionService;
import com.nibbank.monitor.service.LogIngestionService;
import com.nibbank.monitor.service.SampleLogGeneratorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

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
    private final TransactionTraceRepository transactionTraceRepository;
    private final JdbcTemplate jdbcTemplate;

    @org.springframework.beans.factory.annotation.Value("${nib.bootstrap.seed-sample-logs:false}")
    private boolean seedSampleLogs;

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
                           TransactionTraceRepository transactionTraceRepository,
                           JdbcTemplate jdbcTemplate) {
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
        this.transactionTraceRepository = transactionTraceRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(String... args) {
        log.info("Initializing Nib Bank Monitor baseline data...");

        // Resynchronize database auto-increment counters to prevent sequence collision with existing records
        resynchronizeAutoIncrementSequences();

        boolean hasRealIncomingLogs = hasIncomingLogFiles();
        if (hasRealIncomingLogs) {
            resetDemoData();
        }

        seedPermissionsAndRoles();
        seedUsers();
        seedServerNodes();
        seedEncryptedConfigs();

        if (hasRealIncomingLogs) {
            ingestRealIncomingLogs();
            log.info("Real incoming log files ingested successfully from watcher directories.");
        } else if (seedSampleLogs) {
            // Explicit opt-in only: do not generate demo data by default.
            sampleLogGeneratorService.generateSampleLogFiles();
            logIngestionService.ingestDirectory(new java.io.File("./data/logs"), false);
            log.info("Initial sample logs ingested successfully.");
        } else {
            log.info("Baseline clean: {} log records in repository (ready for watch / live ingestion).", logEntryRepository.count());
        }

        // Final sequence sync after seeding
        resynchronizeAutoIncrementSequences();

        log.info("Nib Bank Monitor baseline data initialized successfully.");
    }

    private void ingestRealIncomingLogs() {
        java.io.File[] directories = {
            new java.io.File("./logs/incoming"),
            new java.io.File("./logs/incoming/processed"),
            new java.io.File("./data/logs/watch/incoming"),
            new java.io.File("./data/logs/watch/incoming/processed")
        };

        for (java.io.File dir : directories) {
            if (dir.exists() && dir.isDirectory()) {
                logIngestionService.ingestDirectory(dir, true);
            }
        }
    }

    private boolean hasIncomingLogFiles() {
        java.io.File[] directories = {
            new java.io.File("./logs/incoming"),
            new java.io.File("./logs/incoming/processed"),
            new java.io.File("./data/logs/watch/incoming"),
            new java.io.File("./data/logs/watch/incoming/processed")
        };

        for (java.io.File dir : directories) {
            if (dir.exists() && dir.isDirectory()) {
                java.io.File[] files = dir.listFiles((d, name) -> name.toLowerCase().endsWith(".log") || name.toLowerCase().endsWith(".txt") || name.toLowerCase().endsWith(".csv"));
                if (files != null && files.length > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private void resetDemoData() {
        String[] tables = {
            "transaction_hops",
            "transaction_traces",
            "pii_audit_logs",
            "alerts",
            "logs",
            "system_configs"
        };

        try {
            jdbcTemplate.execute("SET FOREIGN_KEY_CHECKS = 0");
            for (String table : tables) {
                try {
                    jdbcTemplate.execute("TRUNCATE TABLE " + table);
                } catch (Exception ignored) {
                    try {
                        jdbcTemplate.execute("DELETE FROM " + table);
                    } catch (Exception ignoredAgain) {
                        log.debug("Could not reset table {}: {}", table, ignoredAgain.getMessage());
                    }
                }
            }
        } finally {
            try {
                jdbcTemplate.execute("SET FOREIGN_KEY_CHECKS = 1");
            } catch (Exception ignored) {
                // MySQL may not allow this on some installations.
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
                    try {
                        jdbcTemplate.execute("ALTER TABLE " + table + " AUTO_INCREMENT = " + (maxId + 1));
                    } catch (Exception ignored) {
                        try {
                            jdbcTemplate.execute("ALTER TABLE " + table + " ALTER COLUMN id RESTART WITH " + (maxId + 1));
                        } catch (Exception ignored2) {}
                    }
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void seedEncryptedConfigs() {
        if (systemConfigRepository.findByConfigKey("SMTP_PASSWORD").isEmpty()) {
            String encryptedPassword = encryptionService.encrypt("NibSmtpP@ssw0rd2026!");
            SystemConfig config = new SystemConfig(
                "SMTP_PASSWORD",
                encryptedPassword,
                "Nib Bank Enterprise Email Relay SMTP Gateway Password (AES-256-GCM Encrypted)",
                true
            );
            systemConfigRepository.save(config);
            log.info("Seeded AES-256-GCM encrypted SMTP_PASSWORD at rest.");
        }
    }

    private void seedPermissionsAndRoles() {
        Permission pLogsView = getOrCreatePermission("LOGS_VIEW", "View server logs and transaction records");
        Permission pLogsExport = getOrCreatePermission("LOGS_EXPORT", "Export log datasets to CSV/JSON format");
        Permission pServersManage = getOrCreatePermission("SERVERS_MANAGE", "Manage server nodes, view telemetry, inspect health");
        Permission pPiiDecrypt = getOrCreatePermission("PII_DECRYPT", "Unmask and inspect sensitive customer PII");
        Permission pAlertsManage = getOrCreatePermission("ALERTS_MANAGE", "Manage, acknowledge, and resolve security alerts");
        Permission pChatAccess = getOrCreatePermission("CHAT_ACCESS", "Access conversational AI chatbot assistant");

        // Seed Roles
        Role adminRole = roleRepository.findByName("ROLE_ADMIN").orElseGet(() -> {
            Role r = new Role("ROLE_ADMIN", "Full Administrator with unrestricted access");
            r.setPermissions(Set.of(pLogsView, pLogsExport, pServersManage, pPiiDecrypt, pAlertsManage, pChatAccess));
            return roleRepository.save(r);
        });

        Role operatorRole = roleRepository.findByName("ROLE_OPERATOR").orElseGet(() -> {
            Role r = new Role("ROLE_OPERATOR", "NOC & Core Banking Operations Engineer");
            r.setPermissions(Set.of(pLogsView, pLogsExport, pServersManage, pAlertsManage, pChatAccess));
            return roleRepository.save(r);
        });

        Role auditorRole = roleRepository.findByName("ROLE_AUDITOR").orElseGet(() -> {
            Role r = new Role("ROLE_AUDITOR", "Compliance and Security Auditor");
            r.setPermissions(Set.of(pLogsView, pPiiDecrypt));
            return roleRepository.save(r);
        });

        Role supportRole = roleRepository.findByName("ROLE_SUPPORT").orElseGet(() -> {
            Role r = new Role("ROLE_SUPPORT", "Customer Support and Monitoring Desk");
            r.setPermissions(Set.of(pLogsView, pChatAccess));
            return roleRepository.save(r);
        });
    }

    private Permission getOrCreatePermission(String name, String description) {
        return permissionRepository.findByName(name).orElseGet(() ->
            permissionRepository.save(new Permission(name, description))
        );
    }

    private void seedUsers() {
        Role adminRole = roleRepository.findByName("ROLE_ADMIN").orElseThrow();
        Role operatorRole = roleRepository.findByName("ROLE_OPERATOR").orElseThrow();
        Role auditorRole = roleRepository.findByName("ROLE_AUDITOR").orElseThrow();
        Role supportRole = roleRepository.findByName("ROLE_SUPPORT").orElseThrow();

        // 1. Tiruwork -> ROLE_ADMIN
        if (!userRepository.existsByUsername("tiruwork")) {
            User u = new User("tiruwork", passwordEncoder.encode("NibAdmin2026!"),
                "Tiruwork", "tiruwork@nibbank.et", "Executive Security & IT");
            u.addRole(adminRole);
            userRepository.save(u);
            log.info("Default user 'tiruwork' (Tiruwork) created with ROLE_ADMIN.");
        }

        // 2. Emeliya Abraham -> ROLE_OPERATOR
        if (!userRepository.existsByUsername("emeliya")) {
            User u = new User("emeliya", passwordEncoder.encode("NibOperator2026!"),
                "Emeliya Abraham", "emeliya@nibbank.et", "NOC & Integration Operations");
            u.addRole(operatorRole);
            userRepository.save(u);
            log.info("Default user 'emeliya' (Emeliya Abraham) created with ROLE_OPERATOR.");
        }

        // 3. Hilwa Bahru -> ROLE_AUDITOR
        if (!userRepository.existsByUsername("hilwa")) {
            User u = new User("hilwa", passwordEncoder.encode("NibAuditor2026!"),
                "Hilwa Bahru", "hilwa@nibbank.et", "Risk & Compliance Audit");
            u.addRole(auditorRole);
            userRepository.save(u);
            log.info("Default user 'hilwa' (Hilwa Bahru) created with ROLE_AUDITOR.");
        }

        // 4. Taye -> ROLE_SUPPORT
        if (!userRepository.existsByUsername("taye")) {
            User u = new User("taye", passwordEncoder.encode("NibSupport2026!"),
                "Taye", "taye@nibbank.et", "Customer Support & Incident Desk");
            u.addRole(supportRole);
            userRepository.save(u);
            log.info("Default user 'taye' (Taye) created with ROLE_SUPPORT.");
        }

        // Retain admin account as emergency root
        if (!userRepository.existsByUsername("admin")) {
            User admin = new User("admin", passwordEncoder.encode("NibAdmin2026!"),
                "Nib Administrator", "admin@nibbank.et", "Enterprise Security");
            admin.addRole(adminRole);
            userRepository.save(admin);
        }
    }

    private void seedServerNodes() {
        createNodeIfMissing(
            "nib-superapp-srv01",
            "Nib SuperApp API Gateway",
            "10.10.10.21",
            "PRODUCTION",
            "ONLINE",
            "CHANNEL_API",
            "PIPE_DELIMITED",
            "High-throughput mobile and internet banking customer API ingress"
        );

        createNodeIfMissing(
            "nib-wso2-esb01",
            "Nib WSO2 Enterprise Service Bus",
            "10.10.20.15",
            "PRODUCTION",
            "ONLINE",
            "ESB_MIDDLEWARE",
            "XML_BRACKETED",
            "Enterprise integration backbone mediating services and protocol conversions"
        );

        createNodeIfMissing(
            "nib-t24-core01",
            "Nib Temenos T24 Core Banking",
            "10.10.30.50",
            "PRODUCTION",
            "ONLINE",
            "CORE_BANKING",
            "STRUCTURED_TEXT",
            "Primary core banking ledger, account balances, and real-time transaction settlements"
        );

        createNodeIfMissing(
            "nib-ethswitch-gw01",
            "Nib EthSwitch IPS Gateway",
            "10.10.40.12",
            "PRODUCTION",
            "ONLINE",
            "PAYMENT_GATEWAY",
            "XML_BRACKETED",
            "National payment switch interoperability, P2P and instant interbank payments"
        );
    }

    private void createNodeIfMissing(String name, String displayName, String ip, String env,
                                     String status, String type, String logFormat, String desc) {
        if (serverNodeRepository.findByName(name).isEmpty()) {
            ServerNode node = new ServerNode(name, displayName, ip, env, status, type, logFormat, desc);
            serverNodeRepository.save(node);
            log.info("Server node '{}' registered.", name);
        }
    }
}
