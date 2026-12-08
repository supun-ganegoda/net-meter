package com.example.netusage;

import com.example.netusage.core.AdapterFilter;
import com.example.netusage.core.NetworkSampler;
import com.example.netusage.core.SampleTotals;
import com.example.netusage.store.CycleRecord;
import com.example.netusage.store.DailyRecord;
import com.example.netusage.store.UsageStore;
import com.example.netusage.ui.DashboardView;
import com.example.netusage.util.AppData;
import com.example.netusage.util.CycleCalculator;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

public class App extends Application {
    private volatile UsageStore usageStore;
    private volatile NetworkSampler sampler;
    private volatile DashboardView dashboard;
    private volatile boolean rebootedSinceLastRun;
    private volatile LocalDate liveDate;

    private final AtomicLong liveOffPeakBytes = new AtomicLong();
    private final AtomicLong livePeakBytes = new AtomicLong();
    private final AtomicLong liveCycleBytes = new AtomicLong();

    private LocalDate dashboardDate;
    private String liveCycleKey;
    private long initialOffPeakBytes;
    private long initialPeakBytes;
    private long initialCycleUsedBytes;
    private List<DailyRecord> initialWeekRecords = List.of();

    @Override
    public void init() throws Exception {
        usageStore = UsageStore.open(AppData.directory());
        rebootedSinceLastRun = usageStore.detectRebootSinceLastRun();

        dashboardDate = LocalDate.now();
        DailyRecord persistedToday = usageStore.findDaily(dashboardDate).orElse(null);
        if (persistedToday != null) {
            System.out.printf(
                    Locale.ENGLISH,
                    "persisted today offPeakBytes=%d peakBytes=%d%n",
                    persistedToday.offPeakBytes(),
                    persistedToday.peakBytes()
            );
        }

        initialOffPeakBytes = persistedToday == null ? 0 : persistedToday.offPeakBytes();
        initialPeakBytes = persistedToday == null ? 0 : persistedToday.peakBytes();
        initialWeekRecords = usageStore.findDailyBetween(dashboardDate.minusDays(6), dashboardDate);

        String cycleKey = CycleCalculator.cycleFor(dashboardDate).key();
        CycleRecord persistedCycle = usageStore.findCycle(cycleKey).orElse(null);
        initialCycleUsedBytes = persistedCycle == null ? 0 : persistedCycle.totalBytes();
        if (persistedCycle != null) {
            System.out.printf(
                    Locale.ENGLISH,
                    "persisted cycle key=%s offPeakBytes=%d peakBytes=%d%n",
                    persistedCycle.key(),
                    persistedCycle.offPeakBytes(),
                    persistedCycle.peakBytes()
            );
        }

        liveDate = dashboardDate;
        liveCycleKey = cycleKey;
        liveOffPeakBytes.set(initialOffPeakBytes);
        livePeakBytes.set(initialPeakBytes);
        liveCycleBytes.set(initialCycleUsedBytes);
    }

    @Override
    public void start(Stage stage) {
        DashboardView view = new DashboardView(
                dashboardDate,
                initialOffPeakBytes,
                initialPeakBytes,
                initialCycleUsedBytes,
                initialWeekRecords
        );
        view.setActions(null, null, null, Platform::exit);
        dashboard = view;

        Scene scene = new Scene(view, 380, 560);
        scene.getStylesheets().add(getClass().getResource("/styles/app.css").toExternalForm());

        stage.setTitle("Network Usage Widget");
        stage.setScene(scene);
        stage.setResizable(true);
        stage.setMinWidth(440);
        stage.setMinHeight(520);
        stage.setMaxWidth(480);
        stage.setMaxHeight(720);
        stage.show();

        sampler = new NetworkSampler(
                Duration.ofSeconds(5),
                AdapterFilter.defaults(),
                sample -> {
                    usageStore.recordSample(sample);
                    updateDashboard(sample);
                }
        );
        if (rebootedSinceLastRun) {
            sampler.resetCounters();
            System.out.println("reboot detected; in-memory counters reset");
        }
        sampler.start();
    }

    @Override
    public void stop() {
        if (dashboard != null) {
            dashboard.dispose();
        }
        if (sampler != null) {
            sampler.stop();
        }
        if (usageStore != null) {
            try {
                usageStore.close();
            } catch (SQLException exception) {
                System.err.println("Failed to close usage store: " + exception.getMessage());
            }
        }
    }

    private void updateDashboard(SampleTotals sample) {
        LocalDate sampleDate = sample.sampledAt().atZone(ZoneId.systemDefault()).toLocalDate();
        String cycleKey = CycleCalculator.cycleFor(sampleDate).key();
        long offPeak;
        long peak;
        long cycleUsed;

        synchronized (this) {
            if (!sampleDate.equals(liveDate)) {
                liveDate = sampleDate;
                liveOffPeakBytes.set(0);
                livePeakBytes.set(0);
            }
            if (!cycleKey.equals(liveCycleKey)) {
                liveCycleKey = cycleKey;
                liveCycleBytes.set(0);
            }
            offPeak = liveOffPeakBytes.addAndGet(sample.offPeakBytes());
            peak = livePeakBytes.addAndGet(sample.peakBytes());
            cycleUsed = liveCycleBytes.addAndGet(sample.totalBytes());
        }

        DashboardView view = dashboard;
        if (view != null) {
            Platform.runLater(() -> view.updateToday(sampleDate, offPeak, peak, cycleUsed));
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
