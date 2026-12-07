package com.example.netusage.store;

import java.time.LocalDate;

public record CycleRecord(
        String key,
        LocalDate startDate,
        LocalDate endDate,
        long offPeakBytes,
        long peakBytes,
        boolean closed
) {
    public long totalBytes() {
        return offPeakBytes + peakBytes;
    }
}
