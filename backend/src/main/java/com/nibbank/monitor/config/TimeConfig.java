package com.nibbank.monitor.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * Application clock and zone. Stored timestamps are local times in this zone ({@code NIB_TIME_ZONE}, default:
 * the server's zone). Log timestamps from nodes are converted into it (see {@code util/LogTimestamps}).
 */
@Configuration
public class TimeConfig {

    @Bean
    public Clock clock(@Value("${nib.time.zone:}") String zone) {
        return Clock.system(zone == null || zone.isBlank() ? ZoneId.systemDefault() : ZoneId.of(zone.trim()));
    }
}
