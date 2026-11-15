package com.nibbank.monitor.persistence;

import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.net.URL;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every production (MySQL) migration has an H2 mirror with the same version, so the test suite always runs
 * against the migrated schema (validated by Hibernate) instead of a schema generated from the entities.
 */
class MigrationParityTest extends AbstractIntegrationTest {

    private static List<String> versions(String folder) {
        URL url = MigrationParityTest.class.getResource(folder);
        assertNotNull(url, folder + " missing from the classpath");
        File[] files = new File(url.getPath().replace("%20", " ").replace("%28", "(").replace("%29", ")")).listFiles((d, n) -> n.endsWith(".sql"));
        return Arrays.stream(Objects.requireNonNull(files)).map(File::getName).sorted().toList();
    }

    @Test
    @DisplayName("db/migration/mysql and db/migration/h2 contain the same versioned scripts")
    void sameVersionsForBothVendors() {
        List<String> mysql = versions("/db/migration/mysql");
        List<String> h2 = versions("/db/migration/h2");
        assertFalse(mysql.isEmpty());
        assertEquals(mysql, h2, "add the H2 mirror of every new MySQL migration (same file name)");
        assertTrue(mysql.stream().allMatch(n -> n.matches("V\\d+(_\\d+)?__[a-z0-9_]+\\.sql")), mysql.toString());
    }

    @Test
    @DisplayName("The test database was built by Flyway (all migrations applied successfully)")
    void flywayAppliedEveryMigration() {
        int scripts = versions("/db/migration/h2").size();
        Integer applied = jdbc.queryForObject("SELECT COUNT(*) FROM \"flyway_schema_history\" WHERE \"success\" = TRUE AND \"version\" IS NOT NULL", Integer.class);
        assertEquals(scripts, applied);
    }
}
