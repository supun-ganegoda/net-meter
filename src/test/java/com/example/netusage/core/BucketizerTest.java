package com.example.netusage.core;

import com.example.netusage.util.TimeBucket;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BucketizerTest {
    @Test
    void bucketsLocalTimesAtTheSixAmBoundary() {
        Bucketizer bucketizer = new Bucketizer(ZoneId.of("Asia/Colombo"));

        assertEquals(TimeBucket.OFF_PEAK, bucketizer.bucketFor(LocalTime.MIDNIGHT));
        assertEquals(TimeBucket.OFF_PEAK, bucketizer.bucketFor(LocalTime.of(5, 59, 59, 999_999_999)));
        assertEquals(TimeBucket.PEAK, bucketizer.bucketFor(LocalTime.of(6, 0)));
        assertEquals(TimeBucket.PEAK, bucketizer.bucketFor(LocalTime.of(23, 59, 59, 999_999_999)));
    }

    @Test
    void bucketsInstantsUsingTheConfiguredLocalZone() {
        ZoneId zoneId = ZoneId.of("Asia/Colombo");
        Bucketizer bucketizer = new Bucketizer(zoneId);
        Instant fiveThirtyAm = ZonedDateTime.of(2026, 12, 6, 5, 30, 0, 0, zoneId).toInstant();
        Instant sixThirtyAm = ZonedDateTime.of(2026, 12, 6, 6, 30, 0, 0, zoneId).toInstant();

        assertEquals(TimeBucket.OFF_PEAK, bucketizer.bucketFor(fiveThirtyAm));
        assertEquals(TimeBucket.PEAK, bucketizer.bucketFor(sixThirtyAm));
    }
}
