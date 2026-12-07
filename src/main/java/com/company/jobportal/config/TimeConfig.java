package com.company.jobportal.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * Provides a consistent application {@link Clock} for calendar-day business rules.
 */
@Configuration
public class TimeConfig {

    @Bean
    public Clock applicationClock(@Value("${app.timezone:}") String timezone) {
        if (timezone != null && !timezone.isBlank()) {
            return Clock.system(ZoneId.of(timezone.trim()));
        }
        return Clock.systemDefaultZone();
    }
}
