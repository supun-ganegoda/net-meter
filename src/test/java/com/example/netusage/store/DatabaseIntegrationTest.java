package com.example.netusage.store;

import com.example.netusage.core.SampleTotals;
import com.example.netusage.util.CycleCalculator;
import com.example.netusage.util.CycleCalculator.Cycle;
import com.example.netusage.util.TimeBucket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseIntegrationTest {
    @TempDir
    Path tempDir;

    @Test
    void inMemoryDatabasePersistsDailyAndCycleAggregates() throws Exception {
        try (Database database = Database.inMemory()) {
            DailyRepository dailyRepository = new DailyRepository();
            CycleRepository cycleRepository = new CycleRepository();
            LocalDate date = LocalDate.of(2026, 12, 6);
            LocalDateTime offPeakSeenAt = date.atTime(5, 59, 59);
            LocalDateTime peakSeenAt = date.atTime(6, 0, 0);
            Cycle cycle = CycleCalculator.cycleFor(date);
            Cycle oldCycle = CycleCalculator.cycleFor(LocalDate.of(2026, 10, 1));

            database.inTransaction(connection -> {
                dailyRepository.addDelta(connection, date, TimeBucket.OFF_PEAK, 1_000, offPeakSeenAt);
                dailyRepository.addDelta(connection, date, TimeBucket.PEAK, 2_500, peakSeenAt);
                cycleRepository.addDelta(connection, cycle, TimeBucket.OFF_PEAK, 1_000);
                cycleRepository.addDelta(connection, cycle, TimeBucket.PEAK, 2_500);
                cycleRepository.ensureCycle(connection, oldCycle);
                cycleRepository.closeCyclesBefore(connection, cycle.key());
            });

            DailyRecord dailyRecord = database.query(connection -> dailyRepository.findByDate(connection, date))
                    .orElseThrow();
            assertEquals(1_000, dailyRecord.offPeakBytes());
            assertEquals(2_500, dailyRecord.peakBytes());
            assertEquals(3_500, dailyRecord.totalBytes());
            assertEquals(offPeakSeenAt, dailyRecord.firstSeen());
            assertEquals(peakSeenAt, dailyRecord.lastSeen());

            CycleRecord cycleRecord = database.query(connection -> cycleRepository.findByKey(connection, cycle.key()))
                    .orElseThrow();
            assertEquals("2026-11", cycleRecord.key());
            assertEquals(1_000, cycleRecord.offPeakBytes());
            assertEquals(2_500, cycleRecord.peakBytes());
            assertFalse(cycleRecord.closed());

            CycleRecord oldCycleRecord = database.query(connection -> cycleRepository.findByKey(connection, oldCycle.key()))
                    .orElseThrow();
            assertTrue(oldCycleRecord.closed());
        }
    }

    @Test
    void fileDatabaseUsesWriteAheadLogging() throws Exception {
        Path databasePath = tempDir.resolve("usage.db");

        try (Database database = new Database(databasePath)) {
            assertEquals("wal", database.journalMode());
        }
    }

    @Test
    void usageStorePersistsSampleTotalsForCurrentLocalDate() throws Exception {
        ZoneId zoneId = ZoneId.of("UTC");
        try (Database database = Database.inMemory();
             UsageStore store = new UsageStore(database, zoneId)) {
            SampleTotals sample = new SampleTotals(Instant.parse("2026-12-06T05:59:59Z"), 123, 456);

            store.persist(sample);

            DailyRecord record = store.findDaily(LocalDate.of(2026, 12, 6)).orElseThrow();
            assertEquals(123, record.offPeakBytes());
            assertEquals(456, record.peakBytes());

            CycleRecord cycleRecord = store.findCycle("2026-11").orElseThrow();
            assertEquals(123, cycleRecord.offPeakBytes());
            assertEquals(456, cycleRecord.peakBytes());
        }
    }

    @Test
    void resetAllDataClearsDailyAndCycles() throws Exception {
        ZoneId zoneId = ZoneId.of("UTC");
        try (Database database = Database.inMemory();
             UsageStore store = new UsageStore(database, zoneId)) {
            store.persist(new SampleTotals(Instant.parse("2026-12-06T05:59:59Z"), 123, 456));
            assertEquals(1, store.findAllDaily().size());
            assertEquals(1, store.findAllCycles().size());

            store.resetAllData();

            assertTrue(store.findAllDaily().isEmpty());
            assertTrue(store.findAllCycles().isEmpty());
        }
    }

    @Test
    void sixteenthMidnightClosesPreviousCycleAndOpensNextCycle() throws Exception {
        ZoneId zoneId = ZoneId.of("UTC");
        try (Database database = Database.inMemory();
             UsageStore store = new UsageStore(database, zoneId)) {
            store.persist(new SampleTotals(Instant.parse("2026-12-15T23:59:59Z"), 100, 200));
            store.persist(new SampleTotals(Instant.parse("2026-12-16T00:00:00Z"), 300, 400));

            CycleRecord previous = store.findCycle("2026-11").orElseThrow();
            assertEquals(100, previous.offPeakBytes());
            assertEquals(200, previous.peakBytes());
            assertTrue(previous.closed());

            CycleRecord current = store.findCycle("2026-12").orElseThrow();
            assertEquals(LocalDate.of(2026, 12, 16), current.startDate());
            assertEquals(LocalDate.of(2027, 1, 15), current.endDate());
            assertEquals(300, current.offPeakBytes());
            assertEquals(400, current.peakBytes());
            assertFalse(current.closed());

            List<CycleRecord> cycles = store.findAllCycles();
            assertEquals(2, cycles.size());
            assertEquals("2026-11", cycles.get(0).key());
            assertEquals("2026-12", cycles.get(1).key());

            List<DailyRecord> previousDays =
                    store.findDailyBetween(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 12, 15));
            assertEquals(1, previousDays.size());
            assertEquals(LocalDate.of(2026, 12, 15), previousDays.get(0).date());
            assertEquals(300, previousDays.get(0).totalBytes());

            List<DailyRecord> currentDays =
                    store.findDailyBetween(LocalDate.of(2026, 12, 16), LocalDate.of(2027, 1, 15));
            assertEquals(1, currentDays.size());
            assertEquals(LocalDate.of(2026, 12, 16), currentDays.get(0).date());
            assertEquals(700, currentDays.get(0).totalBytes());
        }
    }
}
