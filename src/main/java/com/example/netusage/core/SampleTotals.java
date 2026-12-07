package com.example.netusage.core;

import java.time.Instant;
import java.util.Objects;

public record SampleTotals(Instant sampledAt, long offPeakBytes, long peakBytes) {
    public SampleTotals {
        Objects.requireNonNull(sampledAt, "sampledAt");
        if (offPeakBytes < 0 || peakBytes < 0) {
            throw new IllegalArgumentException("Byte totals must be non-negative");
        }
    }

    public long totalBytes() {
        return offPeakBytes + peakBytes;
    }
}
