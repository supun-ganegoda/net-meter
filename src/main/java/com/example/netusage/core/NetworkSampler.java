package com.example.netusage.core;

import com.example.netusage.util.TimeBucket;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
import java.util.concurrent.TimeUnit;

public final class NetworkSampler implements AutoCloseable {
    private static final Duration DEFAULT_INTERVAL = Duration.ofSeconds(5);
    private static final Duration MIN_INTERVAL = Duration.ofSeconds(1);
    private static final Duration MAX_INTERVAL = Duration.ofSeconds(60);
    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(10);
    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private static final String STATS_SCRIPT = """
            [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
            $adapters = @{}
            Get-NetAdapter -ErrorAction SilentlyContinue | ForEach-Object { $adapters[$_.Name] = $_.InterfaceDescription }
            $rows = @(Get-NetAdapterStatistics -ErrorAction SilentlyContinue | ForEach-Object {
                [PSCustomObject]@{
                    name = $_.Name
                    description = $adapters[$_.Name]
                    receivedBytes = [long]$_.ReceivedBytes
                    sentBytes = [long]$_.SentBytes
                }
            })
            ConvertTo-Json -InputObject $rows -Compress -Depth 3
            """;

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final Duration interval;
    private final AdapterFilter adapterFilter;
    private final Bucketizer bucketizer;
    private final ScheduledExecutorService executor;
    private final Consumer<SampleTotals> totalsListener;
    private final Map<String, Long> previousTotals = new HashMap<>();

    private boolean started;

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
        Objects.requireNonNull(interval, "interval");
        if (interval.compareTo(MIN_INTERVAL) < 0 || interval.compareTo(MAX_INTERVAL) > 0) {
            throw new IllegalArgumentException("Sample interval must be between 1 and 60 seconds");
        }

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

    public synchronized void start() {
        if (started) {
            return;
        }

        started = true;
        System.out.printf(Locale.ENGLISH, "sampler started interval=%ds%n", interval.toSeconds());
        executor.scheduleWithFixedDelay(this::sampleSafely, 0, interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    public synchronized void stop() {
        if (!started) {
            return;
        }

        started = false;
        executor.shutdownNow();
        System.out.println("sampler stopped");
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
        List<AdapterStats> adapters = readAdapterStats();

        long offPeakBytes = 0;
        long peakBytes = 0;
        int includedAdapters = 0;

        for (AdapterStats adapter : adapters) {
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

    private static List<AdapterStats> readAdapterStats() throws IOException, InterruptedException {
        Process process = new ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-ExecutionPolicy",
                "Bypass",
                "-Command",
                STATS_SCRIPT
        ).redirectErrorStream(true).start();

        try {
            if (!process.waitFor(COMMAND_TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("Network statistics query timed out");
            }

            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!output.isEmpty() && output.charAt(0) == '\uFEFF') {
                output = output.substring(1);
            }
            if (process.exitValue() != 0) {
                throw new IOException("Network statistics query failed: " + output);
            }
            if (output.isBlank()) {
                return List.of();
            }

            JsonNode root = OBJECT_MAPPER.readTree(output);
            if (root.isArray()) {
                return OBJECT_MAPPER.convertValue(root, new TypeReference<List<AdapterStats>>() {
                });
            }
            if (root.isObject()) {
                return List.of(OBJECT_MAPPER.treeToValue(root, AdapterStats.class));
            }
            throw new IOException("Unexpected network statistics output: " + output);
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw exception;
        }
    }

    private record AdapterStats(String name, String description, long receivedBytes, long sentBytes) {
    }
}
