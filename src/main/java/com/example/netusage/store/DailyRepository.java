package com.example.netusage.store;

import com.example.netusage.util.TimeBucket;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class DailyRepository {
    private static final String UPSERT = """
            INSERT INTO daily (date, off_peak_bytes, peak_bytes, first_seen, last_seen)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(date) DO UPDATE SET
              off_peak_bytes = daily.off_peak_bytes + excluded.off_peak_bytes,
              peak_bytes = daily.peak_bytes + excluded.peak_bytes,
              first_seen = COALESCE(daily.first_seen, excluded.first_seen),
              last_seen = excluded.last_seen
            """;

    public void addDelta(
            Connection connection,
            LocalDate date,
            TimeBucket bucket,
            long bytes,
            LocalDateTime seenAt
    ) throws SQLException {
        long offPeakBytes = bucket == TimeBucket.OFF_PEAK ? bytes : 0;
        long peakBytes = bucket == TimeBucket.PEAK ? bytes : 0;
        String timestamp = seenAt.toString();

        try (PreparedStatement statement = connection.prepareStatement(UPSERT)) {
            statement.setString(1, date.toString());
            statement.setLong(2, offPeakBytes);
            statement.setLong(3, peakBytes);
            statement.setString(4, timestamp);
            statement.setString(5, timestamp);
            statement.executeUpdate();
        }
    }

    public Optional<DailyRecord> findByDate(Connection connection, LocalDate date) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT date, off_peak_bytes, peak_bytes, first_seen, last_seen FROM daily WHERE date = ?"
        )) {
            statement.setString(1, date.toString());
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? Optional.of(map(resultSet)) : Optional.empty();
            }
        }
    }

    public List<DailyRecord> findAll(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT date, off_peak_bytes, peak_bytes, first_seen, last_seen FROM daily ORDER BY date ASC"
        ); ResultSet resultSet = statement.executeQuery()) {
            List<DailyRecord> records = new ArrayList<>();
            while (resultSet.next()) {
                records.add(map(resultSet));
            }
            return records;
        }
    }

    public List<DailyRecord> findBetween(Connection connection, LocalDate from, LocalDate to) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT date, off_peak_bytes, peak_bytes, first_seen, last_seen " +
                        "FROM daily WHERE date BETWEEN ? AND ? ORDER BY date ASC"
        )) {
            statement.setString(1, from.toString());
            statement.setString(2, to.toString());
            try (ResultSet resultSet = statement.executeQuery()) {
                List<DailyRecord> records = new ArrayList<>();
                while (resultSet.next()) {
                    records.add(map(resultSet));
                }
                return records;
            }
        }
    }

    public void deleteAll(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM daily")) {
            statement.executeUpdate();
        }
    }

    private static DailyRecord map(ResultSet resultSet) throws SQLException {
        String firstSeen = resultSet.getString("first_seen");
        String lastSeen = resultSet.getString("last_seen");
        return new DailyRecord(
                LocalDate.parse(resultSet.getString("date")),
                resultSet.getLong("off_peak_bytes"),
                resultSet.getLong("peak_bytes"),
                firstSeen == null ? null : LocalDateTime.parse(firstSeen),
                lastSeen == null ? null : LocalDateTime.parse(lastSeen)
        );
    }
}
