package com.example.netusage;

import com.example.netusage.core.AdapterFilter;
import com.example.netusage.core.NetworkSampler;
import com.example.netusage.core.SampleTotals;
import com.example.netusage.store.CycleRecord;
import com.example.netusage.store.DailyRecord;
import com.example.netusage.store.UsageStore;
import com.example.netusage.ui.BillingCycleWindow;
import com.example.netusage.ui.DashboardView;
import com.example.netusage.ui.HistoryWindow;
import com.example.netusage.ui.Theme;
import com.example.netusage.ui.TrayManager;
import com.example.netusage.util.AppData;
import com.example.netusage.util.Autostart;
import com.example.netusage.util.CycleCalculator;
import com.example.netusage.util.Format;
import com.example.netusage.util.AppIcons;
import com.example.netusage.util.SingleInstance;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public class App extends Application {
    private volatile UsageStore usageStore;
    private volatile NetworkSampler sampler;
    private volatile DashboardView dashboard;
    private volatile HistoryWindow historyWindow;
    private volatile BillingCycleWindow billingWindow;
    private volatile boolean systemDark;
    private volatile boolean systemDarkResolved;
    private volatile boolean systemDarkPending;
    private volatile TrayManager tray;
    private volatile SingleInstance singleInstance;
    private volatile Stage window;
    private volatile ExecutorService ioExecutor;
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
    private boolean autostartEnabled;
    private boolean trayOnly;
    private boolean trayInstalled;
    private boolean secondaryInstance;

    @Override
    public void init() throws Exception {
        singleInstance = SingleInstance.acquire(AppData.directory(), this::requestShowDashboard);
        if (singleInstance == null) {
            SingleInstance.signalExisting(AppData.directory());
            secondaryInstance = true;
            System.out.println("another instance is running; requested dashboard show");
            return;
        }

        trayOnly = getParameters().getRaw().contains("--tray");
        autostartEnabled = Autostart.isEnabled();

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
        if (secondaryInstance) {
            Platform.exit();
            return;
        }

        Platform.setImplicitExit(false);
        ioExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "ui-io");
            thread.setDaemon(true);
            return thread;
        });
        window = stage;

        DashboardView view = new DashboardView(
                dashboardDate,
                initialOffPeakBytes,
                initialPeakBytes,
                initialCycleUsedBytes,
                initialWeekRecords
        );
        historyWindow = new HistoryWindow(
                stage,
                this::loadDailyHistory,
                ioExecutor,
                exception -> System.err.println("Failed to load history: " + exception.getMessage())
        );
        billingWindow = new BillingCycleWindow(
                stage,
                this::loadBillingCycle,
                ioExecutor,
                exception -> System.err.println("Failed to load billing cycle: " + exception.getMessage())
        );

        view.setActions(this::requestShowHistory, this::requestShowBilling, null, Platform::exit);
        dashboard = view;

        Scene scene = new Scene(view, 380, 560);
        scene.getStylesheets().add(App.class.getResource("/styles/app.css").toExternalForm());

        stage.getIcons().add(AppIcons.mainIcon());
        stage.setTitle("Net meter");
        stage.setScene(scene);
        stage.setResizable(true);
        stage.setMinWidth(440);
        stage.setMinHeight(520);
        stage.setMaxWidth(480);
        stage.setMaxHeight(720);
        stage.setOnCloseRequest(event -> {
            if (trayInstalled) {
                event.consume();
                stage.hide();
                System.out.println("window hidden to tray");
            } else {
                Platform.exit();
            }
        });

        try {
            tray = new TrayManager(
                    autostartEnabled,
                    this::requestShowDashboard,
                    this::requestShowHistory,
                    this::requestShowBilling,
                    null,
                    Platform::exit
            );
            trayInstalled = true;
            updateTrayTooltip(initialOffPeakBytes, initialPeakBytes);
            System.out.println("tray icon installed");
        } catch (Exception exception) {
            trayInstalled = false;
            System.err.println("Failed to install tray icon: " + exception.getMessage());
        }

        if (trayOnly && trayInstalled) {
            System.out.println("started in tray-only mode");
        } else {
            stage.show();
        }

        applyTheme(settings.theme());
        resolveSystemDarkAsync();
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
        if (historyWindow != null) {
            historyWindow.hide();
        }
        if (billingWindow != null) {
            billingWindow.hide();
        }
        if (sampler != null) {
            sampler.stop();
        }
        if (ioExecutor != null) {
            ioExecutor.shutdownNow();
            try {
                ioExecutor.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
        if (usageStore != null) {
            try {
                usageStore.close();
            } catch (SQLException exception) {
                System.err.println("Failed to close usage store: " + exception.getMessage());
            }
        }
        if (tray != null) {
            tray.close();
        }
        if (singleInstance != null) {
            singleInstance.close();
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
            Platform.runLater(() -> {
                view.updateToday(sampleDate, offPeak, peak, cycleUsed);
                updateTrayTooltip(offPeak, peak);
            });
        }
    }

    private void requestShowDashboard() {
        Platform.runLater(() -> {
            Stage stage = window;
            if (stage == null) {
                return;
            }
            if (stage.isIconified()) {
                stage.setIconified(false);
            }
            if (!stage.isShowing()) {
                stage.show();
            }
            stage.toFront();
            stage.requestFocus();
            System.out.println("dashboard shown");
        });
    }

    private void requestShowHistory() {
        Platform.runLater(() -> {
            HistoryWindow currentHistory = historyWindow;
            if (currentHistory == null) {
                return;
            }
            currentHistory.showAndRefresh();
            System.out.println("history window shown");
        });
    }

    private void requestShowBilling() {
        Platform.runLater(() -> {
            BillingCycleWindow currentBilling = billingWindow;
            if (currentBilling == null) {
                return;
            }
            currentBilling.showAndRefresh();
            System.out.println("billing cycle window shown");
        });
    }

    private List<DailyRecord> loadDailyHistory() {
        try {
            return usageStore.findAllDaily();
        } catch (SQLException exception) {
            throw new RuntimeException("Unable to read daily history", exception);
        }
    }

    private BillingCycleWindow.Snapshot loadBillingCycle() {
        try {
            CycleCalculator.Cycle cycle = CycleCalculator.cycleFor(LocalDate.now());
            List<DailyRecord> dailyRecords =
                    usageStore.findDailyBetween(cycle.startDate(), cycle.endDate());
            List<CycleRecord> cycles = usageStore.findAllCycles();
            CycleRecord current = cycles.stream()
                    .filter(record -> record.key().equals(cycle.key()))
                    .findFirst()
                    .orElse(null);

            List<CycleRecord> allCycles = new ArrayList<>(cycles);
            if (current == null) {
                long offPeakBytes = dailyRecords.stream().mapToLong(DailyRecord::offPeakBytes).sum();
                long peakBytes = dailyRecords.stream().mapToLong(DailyRecord::peakBytes).sum();
                current = new CycleRecord(
                        cycle.key(),
                        cycle.startDate(),
                        cycle.endDate(),
                        offPeakBytes,
                        peakBytes,
                        false
                );
                allCycles.add(current);
            }
            return new BillingCycleWindow.Snapshot(cycle, current, dailyRecords, allCycles);
        } catch (SQLException exception) {
            throw new RuntimeException("Unable to read billing cycle", exception);
        }
    }

    private void updateTrayTooltip(long offPeakBytes, long peakBytes) {
        TrayManager currentTray = tray;
        if (currentTray == null) {
            return;
        }

        long totalBytes = Math.addExact(offPeakBytes, peakBytes);
        currentTray.setTooltip(String.format(
                Locale.ENGLISH,
                "Today: %s GB (off %s / peak %s)",
                Format.decimalGigabytes(totalBytes),
                Format.decimalGigabytes(offPeakBytes),
                Format.decimalGigabytes(peakBytes)
        ));
    }

    public static void main(String[] args) {
        System.setProperty("java.awt.headless", "false");
        launch(args);
    }
}
