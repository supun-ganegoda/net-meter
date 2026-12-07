package com.example.netusage.store;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record DailyRecord(
        LocalDate date,
        long offPeakBytes,
        long peakBytes,
        LocalDateTime firstSeen,
        LocalDateTime lastSeen
) {
    public long totalBytes() {
        return offPeakBytes + peakBytes;
    }
}
