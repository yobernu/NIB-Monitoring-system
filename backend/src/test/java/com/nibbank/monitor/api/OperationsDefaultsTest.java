package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.service.ServerStatsReconciler;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Retention is opt-in; node counters come from ingestion and are re-based by the reconciler. */
class OperationsDefaultsTest extends AbstractIntegrationTest {

    @Autowired ServerStatsReconciler reconciler;

    private JsonNode node(String name) throws Exception {
        for (JsonNode n : body(mvc.perform(get("/api/servers").with(as("emeliya"))).andReturn())) {
            if (name.equals(n.get("name").asText())) {
                return n;
            }
        }
        throw new AssertionError("node not listed: " + name);
    }

    @Test
    @DisplayName("Retention is disabled unless a deployment opts in: a manual purge is refused (409)")
    void retentionIsOptIn() throws Exception {
        assertEquals(409, statusOf(post("/api/admin/retention/run").with(as("admin"))));
        assertFalse(body(mvc.perform(get("/api/admin/retention").with(as("admin"))).andReturn()).get("enabled").asBoolean());
    }

    @Test
    @DisplayName("Node counters grow with ingestion (no per-node COUNT) and are re-based on stored rows")
    void countersAndReconciliation() throws Exception {
        long total0 = node("nib-wso2-esb01").get("totalLogCount").asLong();
        long errors0 = node("nib-wso2-esb01").get("errorLogCount").asLong();
        ingest("[2026-10-01 10:00:00.000] [INFO] [nib-wso2-esb01] [Med] <TransactionId>TX-N-1</TransactionId>", "XML_BRACKETED", "nib-wso2-esb01", true);
        ingest("[2026-10-01 10:00:01.000] [ERROR] [nib-wso2-esb01] [Med] <TransactionId>TX-N-2</TransactionId>", "XML_BRACKETED", "nib-wso2-esb01", true);
        assertEquals(total0 + 2, node("nib-wso2-esb01").get("totalLogCount").asLong());
        assertEquals(errors0 + 1, node("nib-wso2-esb01").get("errorLogCount").asLong());

        reconciler.reconcile();
        assertEquals(2, node("nib-wso2-esb01").get("totalLogCount").asLong(), "re-based on the rows actually stored");
        assertEquals(1, node("nib-wso2-esb01").get("errorLogCount").asLong());

        logRepo.deleteAllInBatch(); // e.g. a retention purge
        reconciler.reconcile();
        assertEquals(0, node("nib-wso2-esb01").get("totalLogCount").asLong());
        assertEquals(0, node("nib-wso2-esb01").get("errorLogCount").asLong());
    }
}
