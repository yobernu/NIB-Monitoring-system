package com.nibbank.monitor.mysql;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.service.LogIngestionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Production-database checks that H2 cannot provide. Runs only when NIB_IT_MYSQL_URL is set, e.g.
 * {@code NIB_IT_MYSQL_URL='jdbc:mysql://localhost:3306/nib_it?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC' mvn test -Dtest=MySqlCompatibilityTest}
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "NIB_IT_MYSQL_URL", matches = "jdbc:mysql:.+")
class MySqlCompatibilityTest {

    @DynamicPropertySource
    static void mysql(DynamicPropertyRegistry registry) {
        MySqlTestSupport.register(registry, "NIB_IT_MYSQL_URL");
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired LogIngestionService ingestion;
    @Autowired LogEntryRepository logs;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void clean() {
        MySqlTestSupport.wipeTelemetry(jdbc);
    }

    private void seed() throws Exception {
        String content = String.join("\n",
            "2026-10-01 10:00:01.000 | INFO | nib-superapp-srv01 | TransferService | TX-A-100 | +251911223344 | 700012345678 | 100.00 | Customer transfer alpha",
            "2026-10-01 10:00:02.000 | ERROR | nib-superapp-srv01 | TransferService | TX-B-200 | +251922334455 | 700023456789 | 200.00 | Customer transfer beta failed",
            "2026-10-01 10:00:03.000 | INFO | nib-superapp-srv01 | HealthCheckService | Heartbeat OK",
            "2026-10-01 10:00:04.000 | INFO | nib-superapp-srv01 | BillerService | TXA-9 | - | - | - | Payment for invoice not settled");
        ingestion.ingest(new java.io.ByteArrayInputStream(content.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
            ingestion.nodeContext("nib-superapp-srv01", null), true, null, 0, 0);
    }

    private List<String> search(String term, String scope) throws Exception {
        String token = MySqlTestSupport.login(mvc, mapper, "emeliya", "NibOperator2026!");
        var req = get("/api/logs").param("search", term).header("Authorization", "Bearer " + token);
        if (scope != null) {
            req.param("searchIn", scope);
        }
        JsonNode body = mapper.readTree(mvc.perform(req).andReturn().getResponse().getContentAsString());
        List<String> ids = new ArrayList<>();
        body.get("logs").forEach(n -> ids.add(n.get("transactionId").isNull() ? null : n.get("transactionId").asText()));
        ids.sort(null);
        return ids;
    }

    @Test
    @DisplayName("Flyway applied V1 to V4; FULLTEXT index, triggers, key blocks and the ingestion columns exist")
    void schemaIsMigrated() {
        List<String> versions = jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success = 1 AND version IS NOT NULL ORDER BY installed_rank", String.class);
        assertEquals(List.of("1", "1.1", "2", "3", "4"), versions);
        for (String[] column : new String[][] {
                {"servers", "file_name_patterns"}, {"servers", "status_source"}, {"servers", "last_file_received_at"},
                {"transaction_traces", "response_code"}, {"transaction_traces", "reject_reason"}, {"transaction_traces", "updated_at"},
                {"transaction_hops", "response_code"}, {"ingestion_jobs", "reason_code"}, {"ingestion_jobs", "prefix_sha256"},
                {"ingestion_jobs", "retry_of_job_id"}}) {
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() "
                + "AND table_name = ? AND column_name = ?", Integer.class, column[0], column[1]), column[0] + "." + column[1]);
        }
        for (String index : List.of("idx_tx_trace_status_updated", "idx_job_status_retry", "idx_job_server_status", "idx_job_retry_of", "idx_job_extends")) {
            assertTrue(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND index_name = ?",
                Integer.class, index) > 0, index);
        }
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() "
            + "AND index_name = 'ft_logs_message_service' AND index_type = 'FULLTEXT'", Integer.class));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema = DATABASE() "
            + "AND event_object_table = 'pii_audit_logs'", Integer.class));
        assertEquals(4, jdbc.queryForObject("SELECT COUNT(*) FROM id_generators", Integer.class));
    }

    @Test
    @DisplayName("FR-4.4: the database itself rejects UPDATE and DELETE on the PII audit ledger")
    void auditLedgerIsAppendOnly() {
        jdbc.update("INSERT INTO pii_audit_logs (operator_username, action, record_id, resource_type, masked_data, justification, client_ip, timestamp) "
            + "VALUES ('it', 'UNMASK', 1, 'LOG_ENTRY', 'x', 'compatibility test', '127.0.0.1', NOW(6))");
        DataAccessException update = assertThrows(DataAccessException.class, () -> jdbc.update("UPDATE pii_audit_logs SET justification = 'tampered'"));
        assertTrue(update.getMostSpecificCause().getMessage().contains("append-only"));
        assertThrows(DataAccessException.class, () -> jdbc.update("DELETE FROM pii_audit_logs"));
    }

    @Test
    @DisplayName("Full-text search: word prefixes over message + service, stopwords searchable, index used")
    void fullTextSearch() throws Exception {
        seed();
        assertEquals(List.of("TX-B-200"), search("transfer fail", null));
        assertEquals(List.of("TX-A-100", "TX-B-200"), search("custom", null));
        assertEquals(List.of("TXA-9"), search("biller", null));
        assertEquals(List.of("TXA-9"), search("for invoice", "TEXT"), "built without a stopword list");
        assertEquals(1, search("healthcheck", "TEXT").size());
        assertTrue(search("ransfer", null).isEmpty());

        List<Map<String, Object>> plan = jdbc.queryForList(
            "EXPLAIN SELECT id FROM logs WHERE MATCH(message, service_name) AGAINST('+transfer*' IN BOOLEAN MODE) > 0 ORDER BY timestamp DESC LIMIT 25");
        assertEquals("fulltext", String.valueOf(plan.get(0).get("type")), plan.toString());
    }

    @Test
    @DisplayName("Identifiers: case-insensitive transaction prefix (index range) and exact customer ids")
    void identifierSearch() throws Exception {
        seed();
        assertEquals(List.of("TX-A-100"), search("tx-a", "TRANSACTION"));
        assertEquals(List.of("TX-A-100"), search("0911223344", "CUSTOMER"));
        assertEquals(List.of("TX-B-200"), search("700023456789", null));
        List<Map<String, Object>> plan = jdbc.queryForList("EXPLAIN SELECT id FROM logs WHERE transaction_id LIKE 'TX-A%'");
        assertEquals("range", String.valueOf(plan.get(0).get("type")), plan.toString());
    }

    @Test
    @DisplayName("Pooled keys and batched inserts: unique ids above the migration seed")
    void pooledKeys() throws Exception {
        seed();
        List<Long> ids = logs.findAll().stream().map(LogEntry::getId).toList();
        assertEquals(4, ids.stream().distinct().count());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM transaction_traces WHERE transaction_id = 'TX-A-100'", Integer.class));
    }
}
