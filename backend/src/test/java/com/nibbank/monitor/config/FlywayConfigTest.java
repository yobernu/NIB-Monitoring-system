package com.nibbank.monitor.config;

import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

class FlywayConfigTest {

    @Test
    void binaryLoggingTriggerFailureGetsAnActionableMessage() {
        FlywayException e = new FlywayException("Migration V2 failed", new SQLException(
            "You do not have the SUPER privilege and binary logging is enabled (you *might* want to use the less safe log_bin_trust_function_creators variable)"));
        RuntimeException explained = FlywayConfig.explain(e);
        assertTrue(explained.getMessage().contains("SET PERSIST log_bin_trust_function_creators = 1"));
        assertTrue(explained.getMessage().contains("NIB_FLYWAY_REPAIR=true"));
        assertSame(e, explained.getCause());
    }

    @Test
    void previousFailureSuggestsRepair() {
        RuntimeException explained = FlywayConfig.explain(new FlywayException("Validate failed: Detected failed migration to version 2"));
        assertTrue(explained.getMessage().contains("NIB_FLYWAY_REPAIR=true"));
    }

    @Test
    void otherFailuresPassThrough() {
        FlywayException e = new FlywayException("Found non-empty schema(s) without schema history table");
        assertSame(e, FlywayConfig.explain(e));
    }
}
