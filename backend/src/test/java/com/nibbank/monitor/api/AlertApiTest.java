package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** FR-6.2 paginated alerts + FR-6.3 acknowledgement. */
class AlertApiTest extends AbstractIntegrationTest {

    @BeforeEach
    void seed() {
        ingestPipe("2026-10-01 10:00:00 | INFO | nib-superapp-srv01 | Svc | all good", true);
        ingestPipe("2026-10-01 10:00:01 | WARN | nib-superapp-srv01 | Svc | slow response", true);
        ingestPipe("2026-10-01 10:00:02 | ERROR | nib-superapp-srv01 | PaymentService | TX-E-1 | +251911000001 | 700000000001 | 10.00 | Payment gateway error", true);
        ingest("[2026-10-01 10:00:03] [CRITICAL] [nib-ethswitch-gw01] [IpsGateway] Socket timeout to EthSwitch", "XML_BRACKETED", "nib-ethswitch-gw01", true);
        ingest("[2026-10-01 10:00:04] [ERROR] [nib-wso2-esb01] [Mediator] Mediation fault", "XML_BRACKETED", "nib-wso2-esb01", true);
    }

    private JsonNode alerts(String q) throws Exception {
        return body(mvc.perform(get("/api/alerts" + q).with(as("emeliya"))).andExpect(status().isOk()).andReturn());
    }

    @Test
    @DisplayName("Only ERROR/CRITICAL logs raise alerts; severities map HIGH/CRITICAL")
    void alertsRaisedForErrorAndCriticalOnly() {
        assertEquals(3, alertRepo.count());
        assertEquals(2, alertRepo.countBySeverity(AlertSeverity.HIGH));
        assertEquals(1, alertRepo.countBySeverity(AlertSeverity.CRITICAL));
        AlertEvent payment = alertRepo.findAll().stream().filter(a -> "TX-E-1".equals(a.getTransactionId())).findFirst().orElseThrow();
        assertEquals("nib-superapp-srv01", payment.getServerName());
        assertNotNull(payment.getLogEntryId());
        assertFalse(payment.getAcknowledged());
    }

    @Test
    void pagedEnvelopeWithUnacknowledgedCount() throws Exception {
        JsonNode b = alerts("?page=0&size=2");
        assertEquals(2, b.get("alerts").size());
        assertEquals(3, b.get("totalItems").asInt());
        assertEquals(2, b.get("totalPages").asInt());
        assertEquals(3, b.get("unacknowledgedCount").asInt());
    }

    @Test
    void filters() throws Exception {
        assertEquals(1, alerts("?severity=CRITICAL").get("totalItems").asInt());
        assertEquals(2, alerts("?severity=HIGH").get("totalItems").asInt());
        assertEquals(0, alerts("?acknowledged=true").get("totalItems").asInt());
        assertEquals(1, alerts("?search=ETHSWITCH").get("totalItems").asInt());
        JsonNode multiWord = body(mvc.perform(get("/api/alerts").param("search", "gateway error").with(as("emeliya")))
            .andExpect(status().isOk()).andReturn());
        assertEquals(1, multiWord.get("totalItems").asInt());
        assertEquals(400, statusOf(get("/api/alerts?severity=BOGUS").with(as("emeliya"))));
    }

    @Test
    @DisplayName("Acknowledge records the authenticated operator and decrements the badge")
    void acknowledge() throws Exception {
        Long id = alertRepo.findAll().get(0).getId();
        JsonNode b = body(mvc.perform(post("/api/alerts/" + id + "/acknowledge").with(as("emeliya"))).andExpect(status().isOk()).andReturn());
        assertTrue(b.get("acknowledged").asBoolean());
        assertEquals("emeliya", b.get("acknowledgedBy").asText());
        assertFalse(b.get("acknowledgedAt").isNull());

        assertEquals(2, alerts("").get("unacknowledgedCount").asInt());
        assertEquals(1, alerts("?acknowledged=true").get("totalItems").asInt());
        assertEquals(2, alerts("?acknowledged=false").get("totalItems").asInt());
    }

    @Test
    void acknowledgeTwiceIsIdempotentOnState() throws Exception {
        Long id = alertRepo.findAll().get(0).getId();
        mvc.perform(post("/api/alerts/" + id + "/acknowledge").with(as("emeliya"))).andExpect(status().isOk());
        mvc.perform(post("/api/alerts/" + id + "/acknowledge").with(as("emeliya"))).andExpect(status().isOk());
        assertEquals(2, alertRepo.countByAcknowledgedFalse());
    }

    @Test
    @DisplayName("Acknowledging a non-existent alert returns 404, not 500")
    void acknowledgeUnknownIs404() throws Exception {
        assertEquals(404, statusOf(post("/api/alerts/999999/acknowledge").with(as("emeliya"))));
    }

    @Test
    void activeAlertsEndpoint() throws Exception {
        JsonNode b = body(mvc.perform(get("/api/alerts/active").with(as("emeliya"))).andExpect(status().isOk()).andReturn());
        assertEquals(3, b.size());
    }
}
