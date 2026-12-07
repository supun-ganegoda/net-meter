package com.example.netusage.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.EnumSet;
import java.util.List;

public final class Database implements AutoCloseable {
    private static final String SCHEMA = """
            CREATE TABLE IF NOT EXISTS daily (
              date TEXT PRIMARY KEY,
              off_peak_bytes INTEGER NOT NULL,
              peak_bytes INTEGER NOT NULL,
              first_seen TEXT,
              last_seen TEXT
            );
            CREATE TABLE IF NOT EXISTS cycles (
              cycle_key TEXT PRIMARY KEY,
              start_date TEXT NOT NULL,
              end_date TEXT NOT NULL,
              off_peak_bytes INTEGER NOT NULL,
              peak_bytes INTEGER NOT NULL,
              closed INTEGER NOT NULL DEFAULT 0
            );
            CREATE TABLE IF NOT EXISTS meta (
              key TEXT PRIMARY KEY,
              value TEXT
            );
            """;

    private final Path databasePath;
    private final boolean inMemory;
    private final Connection connection;

    public Database(Path databasePath) throws SQLException {
        this(databasePath, false);
    }

    private Database(Path databasePath, boolean inMemory) throws SQLException {
        this.databasePath = databasePath;
        this.inMemory = inMemory;

        if (!inMemory && databasePath.toAbsolutePath().getParent() != null) {
            try {
                Files.createDirectories(databasePath.toAbsolutePath().getParent());
            } catch (IOException exception) {
                throw new SQLException("Unable to create database directory", exception);
            }
        }

        String url = inMemory
                ? "jdbc:sqlite::memory:"
                : "jdbc:sqlite:" + databasePath.toAbsolutePath().normalize();
        this.connection = DriverManager.getConnection(url);

        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode=WAL");
            statement.execute("PRAGMA synchronous=NORMAL");
            statement.execute("PRAGMA busy_timeout=5000");
            for (String statementSql : SCHEMA.split(";")) {
                if (!statementSql.isBlank()) {
                    statement.execute(statementSql);
                }
            }
        }

        if (!inMemory) {
            restrictOwnerOnly(databasePath);
            restrictOwnerOnly(Path.of(databasePath + "-wal"));
            restrictOwnerOnly(Path.of(databasePath + "-shm"));
        }
    }

    public static Database inMemory() throws SQLException {
        return new Database(Path.of("memory"), true);
    }

    public synchronized void inTransaction(SqlConsumer action) throws SQLException {
        boolean originalAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            action.accept(connection);
            connection.commit();
        } catch (SQLException | RuntimeException exception) {
            try {
                connection.rollback();
            } catch (SQLException rollbackException) {
                exception.addSuppressed(rollbackException);
            }
            throw exception;
        } finally {
            connection.setAutoCommit(originalAutoCommit);
        }
    }

    public synchronized <T> T query(SqlFunction<T> function) throws SQLException {
        return function.apply(connection);
    }

    public synchronized String journalMode() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("PRAGMA journal_mode")) {
            return resultSet.next() ? resultSet.getString(1) : "";
        }
    }

    @Override
    public synchronized void close() throws SQLException {
        connection.close();
    }

    private static void restrictOwnerOnly(Path path) {
        if (!Files.exists(path)) {
            return;
        }

        try {
            AclFileAttributeView view = Files.getFileAttributeView(path, AclFileAttributeView.class);
            if (view == null) {
                return;
            }

            UserPrincipal owner = view.getOwner();
            AclEntry entry = AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(owner)
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                    .build();
            view.setAcl(List.of(entry));
        } catch (IOException | UnsupportedOperationException ignored) {
        }
    }

    @FunctionalInterface
    public interface SqlConsumer {
        void accept(Connection connection) throws SQLException;
    }

    @FunctionalInterface
    public interface SqlFunction<T> {
        T apply(Connection connection) throws SQLException;
    }
}
