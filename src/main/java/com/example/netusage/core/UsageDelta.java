package com.example.netusage.core;

import com.example.netusage.util.TimeBucket;

import java.time.Instant;
import java.util.Objects;

public record UsageDelta(
        Instant sampledAt,
        String adapter,
        long deltaBytes,
        TimeBucket bucket,
        boolean counterReset
) {
    public UsageDelta {
        Objects.requireNonNull(sampledAt, "sampledAt");
        Objects.requireNonNull(adapter, "adapter");
        Objects.requireNonNull(bucket, "bucket");
        if (deltaBytes < 0) {
            throw new IllegalArgumentException("deltaBytes must be non-negative");
        }
    }
}
