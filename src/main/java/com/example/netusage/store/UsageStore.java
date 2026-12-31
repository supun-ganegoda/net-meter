package com.example.netusage.store;

import com.example.netusage.core.BootDetector;
import com.example.netusage.core.SampleTotals;
import com.example.netusage.util.CycleCalculator;
import com.example.netusage.util.CycleCalculator.Cycle;
import com.example.netusage.util.TimeBucket;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.function.IntSupplier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class UsageStore implements AutoCloseable {
    private static final String LAST_BOOT_TIME = "last_boot_time";
    private static final String LAST_SAMPLE_AT = "last_sample_at";

    private final Database database;
    private final DailyRepository dailyRepository = new DailyRepository();
    private final CycleRepository cycleRepository = new CycleRepository();
    private final ExecutorService writeExecutor;
    private final ZoneId zoneId;
    private volatile IntSupplier cycleStartDaySupplier = () -> CycleCalculator.DEFAULT_CYCLE_START_DAY;

    public UsageStore(Database database) {
        this(database, ZoneId.systemDefault());
    }

    public UsageStore(Database database, ZoneId zoneId) {
        this.database = Objects.requireNonNull(database, "database");
        this.zoneId = Objects.requireNonNull(zoneId, "zoneId");
        this.writeExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "usage-db");
            thread.setDaemon(true);
            return thread;
        });
    }

    public static UsageStore open(Path dataDirectory) throws SQLException {
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        return new UsageStore(new Database(dataDirectory.resolve("usage.db")));
    }

    public void recordSample(SampleTotals sample) {
        try {
            writeExecutor.execute(() -> {
                try {
                    persist(sample);
                } catch (Exception exception) {
                    System.err.println("Failed to persist sample: " + exception.getMessage());
                }
            });
        } catch (RuntimeException exception) {
            System.err.println("Failed to queue sample write: " + exception.getMessage());
        }
    }

    public void setCycleStartDaySupplier(IntSupplier supplier) {
        cycleStartDaySupplier = Objects.requireNonNull(supplier, "supplier");
    }

    public boolean detectRebootSinceLastRun() throws SQLException {
        Optional<Instant> currentBootTime = new BootDetector().currentBootTime();
        if (currentBootTime.isEmpty()) {
            return false;
        }

        Optional<Instant> previousBootTime = database.query(connection -> metaGet(connection, LAST_BOOT_TIME))
                .flatMap(UsageStore::parseInstant);
        boolean rebooted = previousBootTime
                .map(previous -> currentBootTime.get().isAfter(previous.plusSeconds(2)))
                .orElse(false);

        Instant bootTime = currentBootTime.get();
        database.inTransaction(connection -> metaSet(connection, LAST_BOOT_TIME, bootTime.toString()));
        return rebooted;
    }

    public Optional<DailyRecord> findDaily(LocalDate date) throws SQLException {
        return database.query(connection -> dailyRepository.findByDate(connection, date));
    }

    public List<DailyRecord> findAllDaily() throws SQLException {
        return database.query(dailyRepository::findAll);
    }

    public List<DailyRecord> findDailyBetween(LocalDate from, LocalDate to) throws SQLException {
        return database.query(connection -> dailyRepository.findBetween(connection, from, to));
    }

    public Optional<CycleRecord> findCycle(String key) throws SQLException {
        return database.query(connection -> cycleRepository.findByKey(connection, key));
    }

    public List<CycleRecord> findAllCycles() throws SQLException {
        return database.query(cycleRepository::findAll);
    }

    public void resetAllData() throws SQLException {
        database.inTransaction(connection -> {
            dailyRepository.deleteAll(connection);
            cycleRepository.deleteAll(connection);
        });
    }

    @Override
    public void close() throws SQLException {
        writeExecutor.shutdown();
        try {
            if (!writeExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                writeExecutor.shutdownNow();
            }
        } catch (InterruptedException exception) {
            writeExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        database.close();
    }

    void persist(SampleTotals sample) throws SQLException {
        LocalDateTime seenAt = sample.sampledAt().atZone(zoneId).toLocalDateTime();
        LocalDate date = seenAt.toLocalDate();
        Cycle cycle = CycleCalculator.cycleFor(date, cycleStartDaySupplier.getAsInt());

        database.inTransaction(connection -> {
            dailyRepository.addDelta(connection, date, TimeBucket.OFF_PEAK, sample.offPeakBytes(), seenAt);
            dailyRepository.addDelta(connection, date, TimeBucket.PEAK, sample.peakBytes(), seenAt);
            cycleRepository.addDelta(connection, cycle, TimeBucket.OFF_PEAK, sample.offPeakBytes());
            cycleRepository.addDelta(connection, cycle, TimeBucket.PEAK, sample.peakBytes());
            cycleRepository.closeCyclesBefore(connection, cycle.key());
            metaSet(connection, LAST_SAMPLE_AT, seenAt.toString());
        });
    }

    static Optional<String> metaGet(Connection connection, String key) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT value FROM meta WHERE key = ?")) {
            statement.setString(1, key);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? Optional.ofNullable(resultSet.getString("value")) : Optional.empty();
            }
        }
    }

    static void metaSet(Connection connection, String key, String value) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO meta (key, value) VALUES (?, ?) " +
                        "ON CONFLICT(key) DO UPDATE SET value = excluded.value"
        )) {
            statement.setString(1, key);
            statement.setString(2, value);
            statement.executeUpdate();
        }
    }

    private static Optional<Instant> parseInstant(String value) {
        try {
            return Optional.of(Instant.parse(value));
        } catch (DateTimeException | NullPointerException exception) {
            return Optional.empty();
        }
    }
}
