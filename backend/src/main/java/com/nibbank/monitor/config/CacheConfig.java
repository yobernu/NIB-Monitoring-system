package com.nibbank.monitor.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Short-lived caches for dashboard aggregates. Every open dashboard polls the statistics every few
 * seconds; with a TTL of a few seconds the database computes each aggregate once per TTL no matter how
 * many operators are watching. {@code nib.cache.stats-ttl=0} disables caching (tests).
 */
@Configuration
@EnableCaching
public class CacheConfig {

    public static final String LOG_STATS = "logStats";
    public static final String TX_STATS = "txStats";
    public static final String LOG_TREND = "logTrend";
    public static final String TX_TREND = "txTrend";

    @Bean
    public CacheManager cacheManager(@Value("${nib.cache.stats-ttl:5s}") Duration ttl) {
        if (ttl.isZero() || ttl.isNegative()) {
            return new NoOpCacheManager();
        }
        CaffeineCacheManager manager = new CaffeineCacheManager(LOG_STATS, TX_STATS, LOG_TREND, TX_TREND);
        manager.setCaffeine(Caffeine.newBuilder().expireAfterWrite(ttl).maximumSize(64));
        manager.setAllowNullValues(false);
        return manager;
    }
}
