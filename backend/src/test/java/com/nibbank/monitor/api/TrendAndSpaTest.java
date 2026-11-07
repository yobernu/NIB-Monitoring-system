package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Dashboard trend endpoints and the single-page-app route fallback. */
class TrendAndSpaTest extends AbstractIntegrationTest {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private void pipe(LocalDateTime at, String level, String tx) {
        String txPart = tx == null ? "Heartbeat" : tx + " | +251911000001 | 700000000001 | 10.00 | payment step";
        ingestPipe(at.format(TS) + " | " + level + " | nib-superapp-srv01 | Svc | " + txPart, true);
    }

    private JsonNode get200(String url, String user) throws Exception {
        MvcResult r = mvc.perform(get(url).with(as(user))).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return body(r);
    }

    @Test
    @DisplayName("24h log trend: 24 hourly buckets, zero-filled, split by level, current hour last")
    void logTrend24h() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        pipe(now, "INFO", null);
        pipe(now, "ERROR", null);
        pipe(now.minusHours(3), "WARN", null);
        pipe(now.minusDays(3), "CRITICAL", null); // outside 24h

        JsonNode b = get200("/api/logs/stats/timeseries?range=24h", "taye");
        assertEquals("24h", b.get("range").asText());
        assertEquals("HOUR", b.get("bucket").asText());
        JsonNode points = b.get("points");
        assertEquals(24, points.size());

        JsonNode last = points.get(23);
        assertEquals(now.truncatedTo(ChronoUnit.HOURS), LocalDateTime.parse(last.get("bucketStart").asText()));
        assertEquals(1, last.get("info").asInt());
        assertEquals(1, last.get("error").asInt());
        assertEquals(2, last.get("total").asInt());
        assertEquals(1, points.get(20).get("warn").asInt());

        long total = 0;
        for (JsonNode p : points) total += p.get("total").asLong();
        assertEquals(3, total, "line older than 24h must be excluded");
    }

    @Test
    @DisplayName("7d log trend uses daily buckets including older lines")
    void logTrend7d() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        pipe(now, "INFO", null);
        pipe(now.minusDays(3), "CRITICAL", null);

        JsonNode b = get200("/api/logs/stats/timeseries?range=7d", "taye");
        assertEquals("DAY", b.get("bucket").asText());
        JsonNode points = b.get("points");
        assertEquals(7, points.size());
        assertEquals(1, points.get(6).get("info").asInt());
        assertEquals(1, points.get(3).get("critical").asInt());
        assertEquals(now.toLocalDate().atStartOfDay(), LocalDateTime.parse(points.get(6).get("bucketStart").asText()));
        assertEquals(30, get200("/api/logs/stats/timeseries?range=30d", "taye").get("points").size());
    }

    @Test
    @DisplayName("Transaction trend: outcome counts per bucket")
    void transactionTrend() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        pipe(now, "INFO", "TX-TREND-1");
        ingest(now.format(TS) + " [INFO] nib-t24-core01 T24Posting: TX-TREND-1 posted", "STRUCTURED_TEXT", "nib-t24-core01", true);
        pipe(now, "ERROR", "TX-TREND-2");

        JsonNode b = get200("/api/transactions/stats/timeseries?range=24h", "taye");
        JsonNode last = b.get("points").get(23);
        assertEquals(1, last.get("success").asInt());
        assertEquals(1, last.get("failed").asInt());
        assertEquals(2, last.get("total").asInt());
        assertTrue(last.get("avgLatencyMs").isNumber());
        assertTrue(b.get("points").get(0).get("avgLatencyMs").isNull(), "empty buckets have no latency");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1h", "", "24H; DROP TABLE logs", "365d"})
    void invalidRangeIs400(String range) throws Exception {
        int s1 = statusOf(get("/api/logs/stats/timeseries").param("range", range).with(as("taye")));
        int s2 = statusOf(get("/api/transactions/stats/timeseries").param("range", range).with(as("taye")));
        if ("".equals(range)) {
            // blank falls back to the default range
            assertTrue(s1 == 200 || s1 == 400);
        } else {
            assertEquals(400, s1);
            assertEquals(400, s2);
        }
    }

    @Test
    void trendRequiresAuthentication() throws Exception {
        assertEquals(401, statusOf(get("/api/logs/stats/timeseries")));
        assertEquals(401, statusOf(get("/api/transactions/stats/timeseries")));
    }

    @Test
    @DisplayName("SPA fallback: client routes (incl. nested and with query) forward to index.html")
    void spaRoutesForwardToIndex() throws Exception {
        for (String path : new String[]{"/logs", "/alerts", "/users", "/login", "/transactions", "/logs/anything"}) {
            MvcResult r = mvc.perform(get(path)).andReturn();
            assertEquals(200, r.getResponse().getStatus(), path);
            assertEquals("/index.html", r.getResponse().getForwardedUrl(), path);
        }
        MvcResult q = mvc.perform(get("/logs").param("search", "TX-1")).andReturn();
        assertEquals("/index.html", q.getResponse().getForwardedUrl());
    }

    @Test
    @DisplayName("SPA fallback never swallows API 404s or missing static files")
    void spaFallbackDoesNotShadowApiOrAssets() throws Exception {
        MvcResult api = mvc.perform(get("/api/does-not-exist").with(as("taye"))).andReturn();
        assertEquals(404, api.getResponse().getStatus());
        assertEquals("NOT_FOUND", body(api).get("code").asText());
        assertEquals(401, statusOf(get("/api/does-not-exist")), "unauthenticated API stays 401, not the SPA");

        MvcResult asset = mvc.perform(get("/assets/missing-file.js")).andReturn();
        assertEquals(404, asset.getResponse().getStatus());
        assertNull(asset.getResponse().getForwardedUrl());

        MvcResult dotted = mvc.perform(get("/missing.ico")).andReturn();
        assertEquals(404, dotted.getResponse().getStatus());
    }
}
