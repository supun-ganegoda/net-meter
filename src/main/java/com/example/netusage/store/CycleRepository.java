package com.example.netusage.store;

import com.example.netusage.util.CycleCalculator.Cycle;
import com.example.netusage.util.TimeBucket;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class CycleRepository {
    private static final String UPSERT = """
            INSERT INTO cycles (cycle_key, start_date, end_date, off_peak_bytes, peak_bytes, closed)
            VALUES (?, ?, ?, ?, ?, 0)
            ON CONFLICT(cycle_key) DO UPDATE SET
              start_date = excluded.start_date,
              end_date = excluded.end_date,
              off_peak_bytes = cycles.off_peak_bytes + excluded.off_peak_bytes,
              peak_bytes = cycles.peak_bytes + excluded.peak_bytes
            """;

    public void ensureCycle(Connection connection, Cycle cycle) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT OR IGNORE INTO cycles (cycle_key, start_date, end_date, off_peak_bytes, peak_bytes, closed) " +
                        "VALUES (?, ?, ?, 0, 0, 0)"
        )) {
            statement.setString(1, cycle.key());
            statement.setString(2, cycle.startDate().toString());
            statement.setString(3, cycle.endDate().toString());
            statement.executeUpdate();
        }
    }

    public void addDelta(Connection connection, Cycle cycle, TimeBucket bucket, long bytes) throws SQLException {
        long offPeakBytes = bucket == TimeBucket.OFF_PEAK ? bytes : 0;
        long peakBytes = bucket == TimeBucket.PEAK ? bytes : 0;

        try (PreparedStatement statement = connection.prepareStatement(UPSERT)) {
            statement.setString(1, cycle.key());
            statement.setString(2, cycle.startDate().toString());
            statement.setString(3, cycle.endDate().toString());
            statement.setLong(4, offPeakBytes);
            statement.setLong(5, peakBytes);
            statement.executeUpdate();
        }
    }

    public void closeCyclesBefore(Connection connection, String cycleKey) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE cycles SET closed = 1 WHERE cycle_key < ? AND closed = 0"
        )) {
            statement.setString(1, cycleKey);
            statement.executeUpdate();
        }
    }

    public Optional<CycleRecord> findByKey(Connection connection, String cycleKey) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT cycle_key, start_date, end_date, off_peak_bytes, peak_bytes, closed " +
                        "FROM cycles WHERE cycle_key = ?"
        )) {
            statement.setString(1, cycleKey);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? Optional.of(map(resultSet)) : Optional.empty();
            }
        }
    }

    public List<CycleRecord> findAll(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT cycle_key, start_date, end_date, off_peak_bytes, peak_bytes, closed " +
                        "FROM cycles ORDER BY cycle_key ASC"
        ); ResultSet resultSet = statement.executeQuery()) {
            List<CycleRecord> records = new ArrayList<>();
            while (resultSet.next()) {
                records.add(map(resultSet));
            }
            return records;
        }
    }

    public void deleteAll(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM cycles")) {
            statement.executeUpdate();
        }
    }

    private static CycleRecord map(ResultSet resultSet) throws SQLException {
        return new CycleRecord(
                resultSet.getString("cycle_key"),
                LocalDate.parse(resultSet.getString("start_date")),
                LocalDate.parse(resultSet.getString("end_date")),
                resultSet.getLong("off_peak_bytes"),
                resultSet.getLong("peak_bytes"),
                resultSet.getInt("closed") != 0
        );
    }
}
