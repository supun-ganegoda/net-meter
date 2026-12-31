package com.example.netusage.util;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

public final class CycleCalculator {
    public static final int DEFAULT_CYCLE_START_DAY = 16;
    private static final DateTimeFormatter KEY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM");

    private CycleCalculator() {
    }

    public static Cycle cycleFor(LocalDate date) {
        return cycleFor(date, DEFAULT_CYCLE_START_DAY);
    }

    public static Cycle cycleFor(LocalDate date, int cycleStartDay) {
        Objects.requireNonNull(date, "date");
        if (cycleStartDay < 1 || cycleStartDay > 28) {
            throw new IllegalArgumentException("Cycle start day must be between 1 and 28");
        }
        YearMonth startMonth = date.getDayOfMonth() >= cycleStartDay
                ? YearMonth.from(date)
                : YearMonth.from(date).minusMonths(1);
        LocalDate startDate = startMonth.atDay(cycleStartDay);
        LocalDate endDate = startMonth.plusMonths(1).atDay(cycleStartDay).minusDays(1);
        return new Cycle(startDate.format(KEY_FORMAT), startDate, endDate);
    }

    public static Cycle currentCycle() {
        return cycleFor(LocalDate.now());
    }

    public record Cycle(String key, LocalDate startDate, LocalDate endDate) {
        public Cycle {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(startDate, "startDate");
            Objects.requireNonNull(endDate, "endDate");
        }

        public boolean contains(LocalDate date) {
            Objects.requireNonNull(date, "date");
            return !date.isBefore(startDate) && !date.isAfter(endDate);
        }
    }
}
