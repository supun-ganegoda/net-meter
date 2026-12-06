package com.example.netusage.core;

import com.example.netusage.util.TimeBucket;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Objects;

public final class Bucketizer {
    private static final LocalTime OFF_PEAK_END = LocalTime.of(6, 0);

    private final ZoneId zoneId;

    public Bucketizer() {
        this(ZoneId.systemDefault());
    }

    public Bucketizer(ZoneId zoneId) {
        this.zoneId = Objects.requireNonNull(zoneId, "zoneId");
    }

    public TimeBucket bucketFor(Instant instant) {
        Objects.requireNonNull(instant, "instant");
        return bucketFor(instant.atZone(zoneId).toLocalTime());
    }

    public TimeBucket bucketFor(LocalDateTime dateTime) {
        Objects.requireNonNull(dateTime, "dateTime");
        return bucketFor(dateTime.toLocalTime());
    }

    public TimeBucket bucketFor(LocalTime time) {
        Objects.requireNonNull(time, "time");
        return time.isBefore(OFF_PEAK_END) ? TimeBucket.OFF_PEAK : TimeBucket.PEAK;
    }
}
