package com.nibbank.monitor.config;

import org.flywaydb.core.api.FlywayException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Start-up migration with operator-friendly failure handling.
 * <ul>
 *   <li>A migration that fails on MySQL is recorded as failed (DDL is not transactional) and blocks every
 *       later start. After fixing the cause, start once with {@code NIB_FLYWAY_REPAIR=true}: the failed entry
 *       is removed and the migration retried. Remove the variable again afterwards (repair also re-aligns
 *       checksums, which must not become a habit).</li>
 *   <li>The most likely first-install failure (audit triggers vs. binary logging) gets an explicit fix.</li>
 * </ul>
 */
@Configuration
public class FlywayConfig {

    private static final Logger log = LoggerFactory.getLogger(FlywayConfig.class);

    @Bean
    public FlywayMigrationStrategy migrationStrategy(@Value("${nib.flyway.repair-before-migrate:false}") boolean repair) {
        return flyway -> {
            if (repair) {
                log.warn("NIB_FLYWAY_REPAIR=true: removing failed migration entries before migrating. Unset it after this start.");
                flyway.repair();
            }
            try {
                flyway.migrate();
            } catch (FlywayException e) {
                throw explain(e);
            }
        };
    }

    static RuntimeException explain(FlywayException e) {
        StringBuilder all = new StringBuilder();
        for (Throwable t = e; t != null; t = t.getCause()) {
            all.append(t.getMessage()).append(' ');
        }
        String text = all.toString();
        if (text.contains("log_bin_trust_function_creators") || text.contains("SUPER privilege")) {
            return new IllegalStateException("Database migration could not create the PII-audit triggers: binary logging is "
                + "enabled and the migration account has no SUPER privilege. Ask the DBA to run "
                + "'SET PERSIST log_bin_trust_function_creators = 1;' then start once with NIB_FLYWAY_REPAIR=true.", e);
        }
        if (text.contains("failed migration") || text.contains("Detected failed migration")) {
            return new IllegalStateException("A previous database migration failed. Fix its cause (see the earlier log), "
                + "then start once with NIB_FLYWAY_REPAIR=true.", e);
        }
        return e;
    }
}
