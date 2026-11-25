package com.nibbank.monitor;

import com.nibbank.monitor.entity.*;
import com.nibbank.monitor.repository.*;
import com.nibbank.monitor.service.ChatbotService;
import com.nibbank.monitor.service.EncryptionService;
import com.nibbank.monitor.service.PiiAuditService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@org.springframework.test.context.TestPropertySource(properties = {
    // This legacy end-to-end test asserts on the generated sample dataset (TX-NIB-10001 ...),
    // so it opts in to seeding and uses its own isolated in-memory database.
    "nib.bootstrap.seed-sample-logs=true",
    "nib.alerts.email.smtp-password=NibSmtpP@ssw0rd2026!",
    "spring.datasource.url=jdbc:h2:mem:legacy;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;IGNORECASE=TRUE;NON_KEYWORDS=TIMESTAMP,USER,VALUE"
})
class NibMonitorApplicationTests {

    @Autowired
    private ServerNodeRepository serverNodeRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PermissionRepository permissionRepository;

    @Autowired
    private LogEntryRepository logEntryRepository;

    @Autowired
    private TransactionTraceRepository transactionTraceRepository;

    @Autowired
    private AlertEventRepository alertEventRepository;

    @Autowired
    private SystemConfigRepository systemConfigRepository;

    @Autowired
    private EncryptionService encryptionService;

    @Autowired
    private PiiAuditService piiAuditService;

    @Autowired
    private ChatbotService chatbotService;

    @Test
    void testEndToEndBackendCapabilities() {
        // 1. Verify 4 core banking servers are initialized
        List<ServerNode> servers = serverNodeRepository.findAll();
        assertEquals(4, servers.size(), "Should have initialized 4 core banking servers");

        assertTrue(serverNodeRepository.findByName("nib-superapp-srv01").isPresent());
        assertTrue(serverNodeRepository.findByName("nib-wso2-esb01").isPresent());
        assertTrue(serverNodeRepository.findByName("nib-t24-core01").isPresent());
        assertTrue(serverNodeRepository.findByName("nib-ethswitch-gw01").isPresent());

        // 2. Verify dynamic RBAC initialization
        assertTrue(permissionRepository.existsByName("LOGS_VIEW"));
        assertTrue(permissionRepository.existsByName("PII_DECRYPT"));
        assertTrue(roleRepository.existsByName("ROLE_ADMIN"));
        assertTrue(roleRepository.existsByName("ROLE_OPERATOR"));
        assertTrue(roleRepository.existsByName("ROLE_AUDITOR"));

        // 3. Verify users & role associations for exact staff personas
        Optional<User> tiruwork = userRepository.findByUsername("tiruwork");
        assertTrue(tiruwork.isPresent());
        assertEquals("Tiruwork", tiruwork.get().getFullName());
        assertTrue(tiruwork.get().getRoles().stream().anyMatch(r -> r.getName().equals("ROLE_ADMIN")));

        Optional<User> emeliya = userRepository.findByUsername("emeliya");
        assertTrue(emeliya.isPresent());
        assertEquals("Emeliya Abraham", emeliya.get().getFullName());
        assertTrue(emeliya.get().getRoles().stream().anyMatch(r -> r.getName().equals("ROLE_OPERATOR")));

        Optional<User> hilwa = userRepository.findByUsername("hilwa");
        assertTrue(hilwa.isPresent());
        assertEquals("Hilwa Bahru", hilwa.get().getFullName());
        assertTrue(hilwa.get().getRoles().stream().anyMatch(r -> r.getName().equals("ROLE_AUDITOR")));

        Optional<User> taye = userRepository.findByUsername("taye");
        assertTrue(taye.isPresent());
        assertEquals("Taye", taye.get().getFullName());
        assertTrue(taye.get().getRoles().stream().anyMatch(r -> r.getName().equals("ROLE_SUPPORT")));

        // 4. Verify Log Ingestion & Server Origin
        List<LogEntry> logs = logEntryRepository.findAll();
        assertFalse(logs.isEmpty(), "Logs should have been ingested from sample files");

        // Verify explicit server attribution
        assertTrue(logs.stream().anyMatch(l -> "nib-superapp-srv01".equals(l.getServerName())));
        assertTrue(logs.stream().anyMatch(l -> "nib-wso2-esb01".equals(l.getServerName())));
        assertTrue(logs.stream().anyMatch(l -> "nib-ethswitch-gw01".equals(l.getServerName())));
        assertTrue(logs.stream().anyMatch(l -> "nib-t24-core01".equals(l.getServerName())));

        // 5. Verify Multi-Hop Correlation
        Optional<TransactionTrace> tx10001 = transactionTraceRepository.findByTransactionId("TX-NIB-10001");
        assertTrue(tx10001.isPresent(), "Transaction TX-NIB-10001 should be correlated");
        assertEquals("SUCCESS", tx10001.get().getStatus());
        assertTrue(tx10001.get().getHops().size() >= 3, "TX-NIB-10001 should have multi-hop traces");

        Optional<TransactionTrace> tx10003 = transactionTraceRepository.findByTransactionId("TX-NIB-10003");
        assertTrue(tx10003.isPresent());
        assertEquals("FAILED", tx10003.get().getStatus());

        // 6. Verify AES-256-GCM Encryption at rest
        String secretSample = "Confidential-Nib-Key-999!";
        String encrypted = encryptionService.encrypt(secretSample);
        assertNotEquals(secretSample, encrypted);
        String decrypted = encryptionService.decrypt(encrypted);
        assertEquals(secretSample, decrypted);

        Optional<SystemConfig> smtpConfig = systemConfigRepository.findByConfigKey("SMTP_PASSWORD");
        assertTrue(smtpConfig.isPresent());
        assertFalse(smtpConfig.get().getEncryptedValue().contains("NibSmtpP@ssw0rd2026!"));
        assertEquals("NibSmtpP@ssw0rd2026!", encryptionService.decrypt(smtpConfig.get().getEncryptedValue()));

        // 7. Verify PII Masking and Audit Logging
        String maskedPhone = PiiAuditService.maskPhone("+251911223344");
        assertEquals("+2519****3344", maskedPhone);
        String maskedAcc = PiiAuditService.maskAccount("100012345678");
        assertEquals("1000****5678", maskedAcc);

        LogEntry firstTxLog = logs.stream().filter(l -> l.getPhoneNumber() != null).findFirst().orElseThrow();
        Map<String, String> unmasked = piiAuditService.unmaskLogPii(firstTxLog.getId(), "auditor", "Incident review #8821", "127.0.0.1");
        assertNotNull(unmasked.get("phoneNumber"));

        // 8. Verify Chatbot Queries
        Map<String, Object> traceChat = chatbotService.processQuery("trace TX-NIB-10001", java.util.Set.of("LOGS_VIEW", "CHAT_ACCESS"));
        assertEquals("TRANSACTION_TRACE", traceChat.get("type"));
        assertTrue(traceChat.get("reply").toString().contains("SUCCESS"));

        Map<String, Object> serverChat = chatbotService.processQuery("show server status", java.util.Set.of("LOGS_VIEW", "CHAT_ACCESS"));
        assertEquals("SERVERS_STATUS", serverChat.get("type"));
        assertTrue(serverChat.get("reply").toString().contains("nib-superapp-srv01"));

        Map<String, Object> statsChat = chatbotService.processQuery("give me dashboard stats", java.util.Set.of("LOGS_VIEW", "CHAT_ACCESS"));
        assertEquals("STATS_SUMMARY", statsChat.get("type"));
    }

    @Autowired
    private com.nibbank.monitor.service.LogIngestionService logIngestionService;

    @Test
    void testBatchLogIngestionAndAutoIncrement() {
        String testLogs = """
            2026-10-01 12:00:00.100 | INFO | nib-superapp-srv01 | PaymentService | TX-BATCH-9001 | +251911000001 | 100099990001 | 500.00 | Batch test log line 1
            2026-10-01 12:00:00.200 | INFO | nib-superapp-srv01 | PaymentService | TX-BATCH-9001 | +251911000001 | 100099990001 | 500.00 | Batch test log line 2
            2026-10-01 12:00:01.000 | WARN | nib-superapp-srv01 | HealthCheck | Server node telemetry check normal
            2026-10-01 12:00:02.100 | ERROR | nib-superapp-srv01 | CoreSettlement | TX-BATCH-9002 | +251911000002 | 100099990002 | 1200.00 | System error simulated | NullPointerException: Settlement failed
            """;

        org.springframework.mock.web.MockMultipartFile multipartFile = new org.springframework.mock.web.MockMultipartFile(
            "file",
            "batch_upload_test.log",
            "text/plain",
            testLogs.getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );

        long beforeCount = logEntryRepository.count();
        long ingested;
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                multipartFile.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
            ingested = logIngestionService.ingest(reader, "PIPE_DELIMITED", "nib-superapp-srv01", true, null, 0, 0).ingested();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        assertEquals(4, ingested, "All 4 batch lines should be ingested without primary key violation");

        long afterCount = logEntryRepository.count();
        assertEquals(beforeCount + 4, afterCount);

        // Verify that all newly ingested logs received valid, unique auto-increment primary keys
        List<LogEntry> batchLogs = logEntryRepository.findAll().stream()
            .filter(l -> l.getTransactionId() != null && l.getTransactionId().startsWith("TX-BATCH-"))
            .toList();

        assertEquals(3, batchLogs.size());
        java.util.Set<Long> ids = new java.util.HashSet<>();
        for (LogEntry l : batchLogs) {
            assertNotNull(l.getId(), "Primary key must not be null");
            assertTrue(l.getId() > 0, "Primary key must be a positive auto-incremented number");
            assertTrue(ids.add(l.getId()), "Primary key must be unique across all ingested logs");
        }

        // Verify correlated traces
        Optional<TransactionTrace> trace = transactionTraceRepository.findByTransactionId("TX-BATCH-9001");
        assertTrue(trace.isPresent());
        assertNotNull(trace.get().getId());
        assertTrue(trace.get().getId() > 0);
    }
}
