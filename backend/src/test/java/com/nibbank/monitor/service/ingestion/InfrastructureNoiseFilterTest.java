package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.service.parser.ParsedLogResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/** FR-1.4 — noise suppression on (level, logger, first message line). */
class InfrastructureNoiseFilterTest {

    @ParameterizedTest(name = "noisy logger: {0}")
    @ValueSource(strings = {"Microsoft.EntityFrameworkCore.Database.Command", "Microsoft.AspNetCore.Hosting.Diagnostics",
        "System.Net.Http.HttpClient.Default.LogicalHandler", "Microsoft.Extensions.Hosting.Internal.Host", "LinqToDB.Data"})
    void dropsFrameworkLoggersBelowWarn(String logger) {
        assertTrue(InfrastructureNoiseFilter.isNoise(LogLevel.INFO, logger, "anything"));
    }

    @ParameterizedTest(name = "ORM/SQL message: {0}")
    @ValueSource(strings = {
        "Executed DbCommand (3ms) [Parameters=[], CommandType='Text', CommandTimeout='30']",
        "SELECT \"t\".\"Id\", \"t\".\"Amount\" FROM \"Transfers\" AS \"t\"",
        "INSERT INTO logs (id) VALUES (1)",
        "UPDATE accounts SET balance = 1",
        "FROM \"Customers\" AS \"c\"",
        "WHERE (\"c\".\"Phone\" = @__phone_0)",
        "Compiling query expression: 'DbSet<Transfer>().Where(t => t.Id == 1)'"
    })
    void dropsOrmChatter(String message) {
        assertTrue(InfrastructureNoiseFilter.isNoise(LogLevel.INFO, "Nib.Api.Repository", message));
    }

    @ParameterizedTest(name = "business message kept: {0}")
    @ValueSource(strings = {
        "Customer requested update of profile email",
        "Customer did select card replacement option",
        "TX-NIB-20003 balance update posted for Account 700000000003",
        "System.IO.IOException: Broken pipe while sending receipt"
    })
    void keepsBusinessMessages(String message) {
        assertFalse(InfrastructureNoiseFilter.isNoise(LogLevel.INFO, "Nib.Api.TransferService", message));
    }

    @ParameterizedTest(name = "{0} from EF Core is kept")
    @CsvSource({"WARN", "ERROR", "CRITICAL"})
    @DisplayName("Never drops WARN and worse — a failing DB call is a real event")
    void neverDropsWarnings(LogLevel level) {
        assertFalse(InfrastructureNoiseFilter.isNoise(level, "Microsoft.EntityFrameworkCore.Database.Command", "Failed executing DbCommand"));
    }

    @Test
    @DisplayName("Only the first message line is judged; an SQL payload on continuation lines does not drop the entry")
    void firstLineOnly() {
        assertFalse(InfrastructureNoiseFilter.isNoise(LogLevel.INFO, "Nib.Api", "Report generated\nSELECT \"a\".\"b\" FROM \"t\""));
    }

    @Test
    void minimumLevels() {
        ParsedLogResult debug = new ParsedLogResult();
        debug.setLogLevel(LogLevel.INFO);
        debug.setRawLevel("DEBUG");
        debug.setServiceName("Nib.Api");
        debug.setMessage("detail");
        assertEquals(InfrastructureNoiseFilter.Verdict.KEEP, InfrastructureNoiseFilter.classify(debug, null));
        assertEquals(InfrastructureNoiseFilter.Verdict.BELOW_MIN_LEVEL, InfrastructureNoiseFilter.classify(debug, "INFO"));
        debug.setRawLevel("INFO");
        assertEquals(InfrastructureNoiseFilter.Verdict.KEEP, InfrastructureNoiseFilter.classify(debug, "INFO"));
        assertEquals(InfrastructureNoiseFilter.Verdict.BELOW_MIN_LEVEL, InfrastructureNoiseFilter.classify(debug, "WARN"));
        debug.setRawLevel(null);
        assertEquals(InfrastructureNoiseFilter.Verdict.KEEP, InfrastructureNoiseFilter.classify(debug, "INFO"), "no level = INFO");
    }

    @Test
    void nullAndBlankAreNotNoise() {
        assertFalse(InfrastructureNoiseFilter.isNoise(LogLevel.INFO, null, null));
        assertFalse(InfrastructureNoiseFilter.isNoise(LogLevel.INFO, null, "   "));
    }
}
