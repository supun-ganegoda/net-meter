package com.example.netusage.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FormatTest {
    @Test
    void formatsBytesAsDecimalGigabytes() {
        assertEquals("0.00 GB", Format.gigabytes(0));
        assertEquals("0.00 GB", Format.gigabytes(1));
        assertEquals("1.00 GB", Format.gigabytes(1_000_000_000L));
        assertEquals("1.50 GB", Format.gigabytes(1_500_000_000L));
        assertEquals("12.35 GB", Format.gigabytes(12_345_000_000L));
    }

    @Test
    void formatsDecimalGigabytesWithoutUnit() {
        assertEquals("2.25", Format.decimalGigabytes(2_250_000_000L));
    }

    @Test
    void rejectsNegativeByteCounts() {
        assertThrows(IllegalArgumentException.class, () -> Format.gigabytes(-1));
    }
}
