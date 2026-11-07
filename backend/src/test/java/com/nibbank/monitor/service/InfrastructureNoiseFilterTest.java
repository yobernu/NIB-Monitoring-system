package com.nibbank.monitor.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FR-1.4 — infrastructure noise & stack trace suppression.
 * Positive cases come straight from the RAD list; negative cases are genuine
 * business log lines that must NOT be dropped.
 */
class InfrastructureNoiseFilterTest {

    @ParameterizedTest(name = "noise dropped: {0}")
    @ValueSource(strings = {
        "   at System.Net.Http.HttpClient.SendAsync(HttpRequestMessage request)",
        "   at Microsoft.AspNetCore.Mvc.Infrastructure.ActionInvoker.Next()",
        "--- End of stack trace from previous location ---",
        "   at lambda_method123(Closure, Object)",
        "System.Net.Http.HttpRequestException: Connection refused",
        "System.IO.IOException: Broken pipe",
        "System.Data.SqlClient.SqlException: timeout",
        "Microsoft.Extensions.Hosting.Internal.Host: Hosting started",
        "2026-10-01 10:00:00 | 20101 | INFO | Microsoft.EntityFrameworkCore.Database.Command | Executed DbCommand (3ms)",
        "SELECT \"t\".\"Id\", \"t\".\"Amount\" FROM \"Transfers\" AS \"t\"",
        "INSERT INTO logs (id) VALUES (1)",
        "FROM \"Customers\" AS \"c\"",
        "WHERE \"c\".\"Phone\" = @__phone_0",
        "ORDER BY \"t\".\"CreatedAt\" DESC",
        ");"
    })
    void dropsInfrastructureNoise(String line) {
        assertTrue(LogIngestionService.isInfrastructureNoise(line));
    }

    @ParameterizedTest(name = "business line kept: {0}")
    @ValueSource(strings = {
        "2026-10-01 10:15:30.100 | INFO | nib-superapp-srv01 | TransferService | TX-NIB-10001 | +251911223344 | 700012345678 | 2500.00 | Customer initiated interbank transfer",
        "[2026-10-01 10:15:30.250] [INFO] [nib-wso2-esb01] [MediatorService] <TransactionId>TX-NIB-10001</TransactionId>",
        "2026-10-01 10:15:31.000 [INFO] nib-t24-core01 T24LivePosting: TX-LIVE-1 Account 700012345678 debited 750.00 ETB"
    })
    void keepsBusinessLines(String line) {
        assertFalse(LogIngestionService.isInfrastructureNoise(line));
    }

    /**
     * Edge cases: genuine business messages that merely contain SQL-like words.
     * The filter uses plain substring matching ("UPDATE ", "SELECT ", "SYSTEM.IO" ...),
     * so these are expected to FAIL today — they document false positives (data loss).
     */
    @ParameterizedTest(name = "false-positive guard: {0}")
    @ValueSource(strings = {
        "2026-10-01 10:00:00 | INFO | nib-superapp-srv01 | ProfileService | TX-NIB-20001 | +251911000001 | 700000000001 | 0.00 | Customer requested update of profile email",
        "2026-10-01 10:00:00 | INFO | nib-superapp-srv01 | CardService | TX-NIB-20002 | +251911000002 | 700000000002 | 0.00 | Customer did select card replacement option",
        "2026-10-01 10:00:00 [INFO] nib-t24-core01 Ledger: TX-NIB-20003 balance update posted for Account 700000000003"
    })
    void doesNotDropBusinessLinesContainingSqlWords(String line) {
        assertFalse(LogIngestionService.isInfrastructureNoise(line),
            "Business transaction line was classified as infrastructure noise and would be silently dropped");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void nullOrBlankIsNotNoise(String line) {
        assertFalse(LogIngestionService.isInfrastructureNoise(line));
    }
}
