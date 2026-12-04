package com.codebite.common.time;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UtcDayTest {

    @Test
    void todayIsTheUtcDay_whateverZoneTheClockCarries() {
        // 23:30 UTC on 1 January is 08:30 on 2 January in Seoul.
        Clock seoulClock = Clock.fixed(Instant.parse("2026-01-01T23:30:00Z"), ZoneId.of("Asia/Seoul"));

        assertEquals(LocalDate.of(2026, 1, 1), UtcDay.today(seoulClock));
    }

}
