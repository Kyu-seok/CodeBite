package com.codebite.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * The {@link Clock} the services that decide a UTC day (docs/adr/0001) read today and now
 * through: AdminAnalyticsService, StreakService, ReviewService and ProfileService. A test that
 * pins a day around midnight supplies a {@link Clock#fixed} instead.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
