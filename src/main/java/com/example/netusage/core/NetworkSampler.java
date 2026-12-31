package com.example.netusage.core;

import com.example.netusage.core.AdapterDiscovery.AdapterInfo;
import com.example.netusage.util.TimeBucket;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public final class NetworkSampler implements AutoCloseable {
    private static final Duration DEFAULT_INTERVAL = Duration.ofSeconds(5);
    private static final Duration MIN_INTERVAL = Duration.ofSeconds(1);
    private static final Duration MAX_INTERVAL = Duration.ofSeconds(60);
    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(10);
    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private final Bucketizer bucketizer;
    private final ScheduledExecutorService executor;
    private final Consumer<SampleTotals> totalsListener;
    private final Map<String, Long> previousTotals = new HashMap<>();

    private volatile Duration interval;
    private volatile AdapterFilter adapterFilter;
    private boolean started;
    private ScheduledFuture<?> scheduledTask;

    public NetworkSampler() {
        this(DEFAULT_INTERVAL, AdapterFilter.defaults(), totals -> {
        });
    }

    public NetworkSampler(Duration interval, AdapterFilter adapterFilter) {
        this(interval, adapterFilter, totals -> {
        });
    }

    public NetworkSampler(
            Duration interval,
            AdapterFilter adapterFilter,
            Consumer<SampleTotals> totalsListener
    ) {
        validateInterval(interval);

        this.interval = interval;
        this.adapterFilter = Objects.requireNonNull(adapterFilter, "adapterFilter");
        this.totalsListener = Objects.requireNonNull(totalsListener, "totalsListener");
        this.bucketizer = new Bucketizer();
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "network-sampler");
            thread.setDaemon(true);
            return thread;
        });
    }

    public Duration interval() {
        return interval;
    }

    public synchronized void setInterval(Duration newInterval) {
        validateInterval(newInterval);
        interval = newInterval;
        if (started) {
            if (scheduledTask != null) {
                scheduledTask.cancel(false);
            }
            scheduledTask = executor.scheduleWithFixedDelay(
                    this::sampleSafely, newInterval.toMillis(), newInterval.toMillis(), TimeUnit.MILLISECONDS);
        }
        System.out.printf(Locale.ENGLISH, "sampler interval updated interval=%ds%n", newInterval.toSeconds());
    }

    public void setAdapterFilter(AdapterFilter newAdapterFilter) {
        adapterFilter = Objects.requireNonNull(newAdapterFilter, "adapterFilter");
    }

    public synchronized void start() {
        if (started) {
            return;
        }

        started = true;
        System.out.printf(Locale.ENGLISH, "sampler started interval=%ds%n", interval.toSeconds());
        scheduledTask = executor.scheduleWithFixedDelay(this::sampleSafely, 0, interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    public synchronized void stop() {
        if (!started) {
            return;
        }

        started = false;
        if (scheduledTask != null) {
            scheduledTask.cancel(false);
            scheduledTask = null;
        }
        executor.shutdownNow();
        System.out.println("sampler stopped");
    }

    private static void validateInterval(Duration value) {
        Objects.requireNonNull(value, "interval");
        if (value.compareTo(MIN_INTERVAL) < 0 || value.compareTo(MAX_INTERVAL) > 0) {
            throw new IllegalArgumentException("Sample interval must be between 1 and 60 seconds");
        }
    }

    public synchronized void resetCounters() {
        previousTotals.clear();
    }

    @Override
    public void close() {
        stop();
    }

    private void sampleSafely() {
        try {
            sample();
        } catch (Exception exception) {
            System.err.println("Sampler tick failed: " + exception.getMessage());
        }
    }

    private void sample() throws IOException, InterruptedException {
        Instant sampledAt = Instant.now();
        TimeBucket bucket = bucketizer.bucketFor(sampledAt);
        List<AdapterInfo> adapters = AdapterDiscovery.load(COMMAND_TIMEOUT);

        long offPeakBytes = 0;
        long peakBytes = 0;
        int includedAdapters = 0;

        for (AdapterInfo adapter : adapters) {
            if (adapter.name() == null || adapter.name().isBlank()) {
                continue;
            }
            if (!adapterFilter.isIncluded(adapter.name(), adapter.description())) {
                continue;
            }

            includedAdapters++;
            long currentTotal = Math.addExact(adapter.receivedBytes(), adapter.sentBytes());
            Long previousTotal = previousTotals.put(adapter.name(), currentTotal);

            long deltaBytes = 0;
            boolean counterReset = false;
            if (previousTotal != null) {
                if (currentTotal >= previousTotal) {
                    deltaBytes = currentTotal - previousTotal;
                } else {
                    counterReset = true;
                }
            }

            if (bucket == TimeBucket.OFF_PEAK) {
                offPeakBytes += deltaBytes;
            } else {
                peakBytes += deltaBytes;
            }

            logDelta(new UsageDelta(sampledAt, adapter.name(), deltaBytes, bucket, counterReset));
        }

        SampleTotals totals = new SampleTotals(sampledAt, offPeakBytes, peakBytes);
        logSummary(totals, includedAdapters);

        try {
            totalsListener.accept(totals);
        } catch (RuntimeException exception) {
            System.err.println("Sample listener failed: " + exception.getMessage());
        }
    }

    private static void logSummary(SampleTotals totals, int includedAdapters) {
        System.out.printf(
                Locale.ENGLISH,
                "ts=%s sampleTotal offPeakBytes=%d peakBytes=%d adapters=%d%n",
                LOG_TIME.format(totals.sampledAt()),
                totals.offPeakBytes(),
                totals.peakBytes(),
                includedAdapters
        );
    }

    private static void logDelta(UsageDelta delta) {
        System.out.printf(
                Locale.ENGLISH,
                "ts=%s adapter=\"%s\" deltaBytes=%d bucket=%s%s%n",
                LOG_TIME.format(delta.sampledAt()),
                delta.adapter(),
                delta.deltaBytes(),
                delta.bucket().label(),
                delta.counterReset() ? " counterReset=true" : ""
        );
    }
}
