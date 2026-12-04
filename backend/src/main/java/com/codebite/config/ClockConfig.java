package com.codebite.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * The one {@link Clock} the backend reads the time through, in UTC since a day is a UTC day
 * (docs/adr/0001). A test that pins a day around midnight hands a service {@link Clock#fixed}.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
