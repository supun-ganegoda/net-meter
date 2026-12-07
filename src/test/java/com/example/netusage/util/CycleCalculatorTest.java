package com.example.netusage.util;

import com.example.netusage.util.CycleCalculator.Cycle;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CycleCalculatorTest {
    @Test
    void cycleStartsOnSixteenthAndEndsFollowingFifteenth() {
        Cycle cycle = CycleCalculator.cycleFor(LocalDate.of(2026, 11, 16));

        assertEquals("2026-11", cycle.key());
        assertEquals(LocalDate.of(2026, 11, 16), cycle.startDate());
        assertEquals(LocalDate.of(2026, 12, 15), cycle.endDate());
    }

    @Test
    void firstHalfOfMonthBelongsToPreviousCycle() {
        Cycle cycle = CycleCalculator.cycleFor(LocalDate.of(2026, 12, 15));

        assertEquals("2026-11", cycle.key());
        assertEquals(LocalDate.of(2026, 11, 16), cycle.startDate());
        assertEquals(LocalDate.of(2026, 12, 15), cycle.endDate());
    }

    @Test
    void sixteenthOpensTheNextCycle() {
        Cycle cycle = CycleCalculator.cycleFor(LocalDate.of(2026, 12, 16));

        assertEquals("2026-12", cycle.key());
        assertEquals(LocalDate.of(2026, 12, 16), cycle.startDate());
        assertEquals(LocalDate.of(2027, 1, 15), cycle.endDate());
    }

    @Test
    void handlesYearBoundary() {
        Cycle cycle = CycleCalculator.cycleFor(LocalDate.of(2026, 1, 1));

        assertEquals("2025-12", cycle.key());
        assertEquals(LocalDate.of(2025, 12, 16), cycle.startDate());
        assertEquals(LocalDate.of(2026, 1, 15), cycle.endDate());
        assertTrue(cycle.contains(LocalDate.of(2025, 12, 16)));
        assertTrue(cycle.contains(LocalDate.of(2026, 1, 15)));
        assertFalse(cycle.contains(LocalDate.of(2026, 1, 16)));
    }
}
