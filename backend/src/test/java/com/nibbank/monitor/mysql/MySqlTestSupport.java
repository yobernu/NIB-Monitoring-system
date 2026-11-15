package com.nibbank.monitor.mysql;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Points a Spring test context at a real MySQL 8 schema given by environment variables, so the production
 * migrations (db/migration/mysql), the FULLTEXT index, triggers and JDBC batching are exercised for real.
 * Use a dedicated scratch schema: the tests delete telemetry rows in it.
 */
final class MySqlTestSupport {

    private MySqlTestSupport() {
    }

    static void register(DynamicPropertyRegistry r, String urlVariable) {
        r.add("spring.datasource.url", () -> System.getenv(urlVariable));
        r.add("spring.datasource.username", () -> envOr("NIB_IT_MYSQL_USER", "root"));
        r.add("spring.datasource.password", () -> envOr("NIB_IT_MYSQL_PASSWORD", "root"));
        r.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        r.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.MySQLDialect");
    }

    static String envOr(String name, String fallback) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? fallback : v;
    }

    /** Telemetry only; the PII audit ledger is append-only (and protected by triggers). */
    static void wipeTelemetry(JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM ingestion_jobs");
        jdbc.update("DELETE FROM incidents");
        jdbc.update("DELETE FROM alerts");
        jdbc.update("DELETE FROM transaction_hops");
        jdbc.update("DELETE FROM transaction_traces");
        jdbc.update("DELETE FROM logs");
    }

    static String login(MockMvc mvc, ObjectMapper mapper, String user, String password) throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(Map.of("username", user, "password", password)))).andReturn();
        return mapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
    }
}
