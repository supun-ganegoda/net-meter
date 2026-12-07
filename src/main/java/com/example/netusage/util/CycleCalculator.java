package com.example.netusage.util;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

public final class CycleCalculator {
    private static final int CYCLE_START_DAY = 16;
    private static final DateTimeFormatter KEY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM");

    private CycleCalculator() {
    }

    public static Cycle cycleFor(LocalDate date) {
        Objects.requireNonNull(date, "date");
        YearMonth startMonth = date.getDayOfMonth() >= CYCLE_START_DAY
                ? YearMonth.from(date)
                : YearMonth.from(date).minusMonths(1);
        LocalDate startDate = startMonth.atDay(CYCLE_START_DAY);
        LocalDate endDate = startMonth.plusMonths(1).atDay(CYCLE_START_DAY - 1);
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
