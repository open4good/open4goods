package org.open4goods.mcpserver.config;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Clock of the server, replaced in tests.
 */
@Configuration
public class ClockConfig {

    /**
     * @return the Paris clock, the time zone of the commercial events
     */
    @Bean
    public Clock clock() {
        return Clock.system(ZoneId.of("Europe/Paris"));
    }
}
