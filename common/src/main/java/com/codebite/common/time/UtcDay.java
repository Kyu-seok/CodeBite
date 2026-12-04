package com.codebite.common.time;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

/** Today as a UTC day (ADR 0001), whatever zone the clock carries. */
public final class UtcDay {

    private UtcDay() {
    }

    public static LocalDate today(Clock clock) {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }
}
