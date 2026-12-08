package com.example.netusage.util;

import java.util.Locale;

public final class Format {
    private static final double BYTES_PER_GB = 1_000_000_000.0;

    private Format() {
    }

    public static String gigabytes(long bytes) {
        return decimalGigabytes(bytes) + " GB";
    }

    public static String decimalGigabytes(long bytes) {
        if (bytes < 0) {
            throw new IllegalArgumentException("Byte count must be non-negative");
        }
        return String.format(Locale.ENGLISH, "%.2f", bytes / BYTES_PER_GB);
    }
}
