package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.PiiAuditLog;
import com.nibbank.monitor.repository.PiiAuditLogRepository;
import com.nibbank.monitor.service.LogIngestionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** FR-4.4 audit attribution through real HTTP (embedded Tomcat). Behind the bank reverse proxy (native strategy, trusted internal proxy) the ledger records the client from X-Forwarded-For. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "server.forward-headers-strategy=native")
class ClientAddressBehindProxyTest {

    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper mapper;
    @Autowired LogIngestionService ingestion;
    @Autowired PiiAuditLogRepository audit;

    @Test
    @DisplayName("Behind the bank reverse proxy (native strategy, trusted internal proxy) the ledger records the client from X-Forwarded-For")
    void unmaskAuditRecordsTheRightClientAddress() throws Exception {
        LogEntry line = ingestion.ingestLogLine("2026-10-01 10:00:00.000 | INFO | nib-superapp-srv01 | Svc | TX-IP-native | +251911223344 | 700012345678 | 1.00 | ip check",
            "PIPE_DELIMITED", "nib-superapp-srv01", true);

        HttpHeaders json = new HttpHeaders();
        json.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> login = http.postForEntity("/api/auth/login",
            new HttpEntity<>(mapper.writeValueAsString(Map.of("username", "hilwa", "password", "NibAuditor2026!")), json), String.class);
        String token = mapper.readTree(login.getBody()).get("token").asText();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        headers.add("X-Forwarded-For", "203.0.113.7");
        ResponseEntity<String> unmask = http.postForEntity("/api/logs/" + line.getId() + "/unmask",
            new HttpEntity<>(mapper.writeValueAsString(Map.of("justification", "Dispute CR-IP verification")), headers), String.class);
        assertEquals(200, unmask.getStatusCode().value(), unmask.getBody());

        PiiAuditLog entry = audit.findAllByOrderByTimestampDesc(org.springframework.data.domain.PageRequest.of(0, 50)).stream().filter(a -> line.getId().equals(a.getRecordId())).findFirst().orElseThrow();
        assertEquals("203.0.113.7", entry.getClientIp());
    }
}
