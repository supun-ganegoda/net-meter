package com.example.netusage.util;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class SingleInstance implements AutoCloseable {
    private static final String LOCK_FILE = "instance.lock";
    private static final String SHOW_MARKER = "show-window.signal";

    private final FileChannel channel;
    private final FileLock lock;
    private final Path marker;
    private final Runnable onShowRequested;
    private final ScheduledExecutorService watcher;

    private SingleInstance(
            FileChannel channel,
            FileLock lock,
            Path marker,
            Runnable onShowRequested
    ) {
        this.channel = channel;
        this.lock = lock;
        this.marker = marker;
        this.onShowRequested = Objects.requireNonNull(onShowRequested, "onShowRequested");
        this.watcher = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "instance-watcher");
            thread.setDaemon(true);
            return thread;
        });
    }

    public static SingleInstance acquire(Path dataDirectory, Runnable onShowRequested) throws IOException {
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Files.createDirectories(dataDirectory);

        Path lockPath = dataDirectory.resolve(LOCK_FILE);
        FileChannel channel = FileChannel.open(
                lockPath,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE
        );

        FileLock lock;
        try {
            lock = channel.tryLock();
        } catch (OverlappingFileLockException exception) {
            lock = null;
        }

        if (lock == null) {
            channel.close();
            return null;
        }

        Path marker = dataDirectory.resolve(SHOW_MARKER);
        Files.deleteIfExists(marker);

        SingleInstance instance = new SingleInstance(channel, lock, marker, onShowRequested);
        instance.startWatching();
        return instance;
    }

    public static void signalExisting(Path dataDirectory) throws IOException {
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Files.createDirectories(dataDirectory);
        Files.writeString(
                dataDirectory.resolve(SHOW_MARKER),
                Long.toString(System.currentTimeMillis()),
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE
        );
    }

    @Override
    public void close() {
        watcher.shutdownNow();
        try {
            lock.release();
        } catch (IOException ignored) {
        }
        try {
            channel.close();
        } catch (IOException ignored) {
        }
    }

    private void startWatching() {
        watcher.scheduleWithFixedDelay(this::checkForShowRequest, 300, 500, TimeUnit.MILLISECONDS);
    }

    private void checkForShowRequest() {
        if (!Files.exists(marker)) {
            return;
        }

        try {
            Files.deleteIfExists(marker);
        } catch (IOException ignored) {
        }

        try {
            onShowRequested.run();
        } catch (RuntimeException exception) {
            System.err.println("Failed to handle existing instance request: " + exception.getMessage());
        }
    }
}
