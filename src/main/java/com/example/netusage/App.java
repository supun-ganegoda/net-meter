package com.example.netusage;

import com.example.netusage.core.AdapterDiscovery;
import com.example.netusage.core.AdapterFilter;
import com.example.netusage.core.NetworkSampler;
import com.example.netusage.core.SampleTotals;
import com.example.netusage.store.AppSettings;
import com.example.netusage.store.CycleRecord;
import com.example.netusage.store.DailyRecord;
import com.example.netusage.store.SettingsStore;
import com.example.netusage.store.UsageStore;
import com.example.netusage.ui.BillingCycleWindow;
import com.example.netusage.ui.DashboardView;
import com.example.netusage.ui.HistoryWindow;
import com.example.netusage.ui.SettingsWindow;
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

import java.io.IOException;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.PatternSyntaxException;

public class App extends Application {
    private volatile UsageStore usageStore;
    private volatile NetworkSampler sampler;
    private volatile DashboardView dashboard;
    private volatile HistoryWindow historyWindow;
    private volatile BillingCycleWindow billingWindow;
    private volatile SettingsWindow settingsWindow;
    private volatile AppSettings settings;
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

        SettingsStore settingsStore = new SettingsStore();
        AppSettings loadedSettings;
        try {
            loadedSettings = settingsStore.load(AppData.directory());
        } catch (Exception exception) {
            System.err.println("Failed to load settings: " + exception.getMessage());
            loadedSettings = AppSettings.defaults();
        }
        settings = loadedSettings;
        String detectedInstallPath = detectInstallPath();
        boolean settingsChanged = false;
        if (settings.installPath() == null && detectedInstallPath != null) {
            settings = settings.withInstallPath(detectedInstallPath);
            settingsChanged = true;
        }
        if (settings.autostart() != autostartEnabled) {
            settings = settings.withAutostart(autostartEnabled);
            settingsChanged = true;
        }
        if (settingsChanged) {
            try {
                settingsStore.save(AppData.directory(), settings);
            } catch (Exception exception) {
                System.err.println("Failed to save settings: " + exception.getMessage());
            }
        }

        usageStore = UsageStore.open(AppData.directory());
        usageStore.setCycleStartDaySupplier(this::currentCycleStartDay);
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

        String cycleKey = CycleCalculator.cycleFor(dashboardDate, currentCycleStartDay()).key();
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
        view.setPackageSizeBytes(settings.packageSizeBytes());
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
        billingWindow.setCycleStartDay(settings.cycleStartDay());
        settingsWindow = new SettingsWindow(
                stage,
                settings,
                this::loadAdapters,
                ioExecutor,
                this::applySettings,
                this::resetAllData,
                exception -> System.err.println("Failed to apply settings: " + exception.getMessage())
        );

        view.setActions(this::requestShowHistory, this::requestShowBilling, this::requestShowSettings, Platform::exit);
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
        stage.setAlwaysOnTop(settings.alwaysOnTop());
        if (settings.windowX() != null && settings.windowY() != null) {
            stage.setX(settings.windowX());
            stage.setY(settings.windowY());
        }
        if (settings.windowWidth() != null) {
            stage.setWidth(settings.windowWidth());
        }
        if (settings.windowHeight() != null) {
            stage.setHeight(settings.windowHeight());
        }
        stage.setOnCloseRequest(event -> {
            captureWindowBounds();
            persistSettingsSync();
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
                    this::requestShowSettings,
                    Platform::exit
            );
            tray.setAutostartChangedListener(this::onTrayAutostartChanged);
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

        AdapterFilter initialFilter;
        try {
            initialFilter = new AdapterFilter(settings.adapterExclusions());
        } catch (PatternSyntaxException exception) {
            System.err.println("Invalid adapter exclude regex in settings: " + exception.getMessage());
            initialFilter = AdapterFilter.defaults();
        }
        sampler = new NetworkSampler(
                Duration.ofSeconds(settings.sampleIntervalSeconds()),
                initialFilter,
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
        if (settingsWindow != null) {
            settingsWindow.hide();
        }
        captureWindowBounds();
        persistSettingsSync();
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
        String cycleKey = CycleCalculator.cycleFor(sampleDate, currentCycleStartDay()).key();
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

    private List<AdapterDiscovery.AdapterInfo> loadAdapters() {
        try {
            return AdapterDiscovery.load();
        } catch (IOException exception) {
            throw new RuntimeException("Unable to load network adapters", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Unable to load network adapters", exception);
        }
    }

    private int currentCycleStartDay() {
        AppSettings current = settings;
        return current == null ? CycleCalculator.DEFAULT_CYCLE_START_DAY : current.cycleStartDay();
    }

    private void requestShowSettings() {
        Platform.runLater(() -> {
            SettingsWindow currentSettings = settingsWindow;
            AppSettings current = settings;
            if (currentSettings == null || current == null) {
                return;
            }
            currentSettings.showAndRefresh(current);
            System.out.println("settings window shown");
        });
    }

    private void onTrayAutostartChanged(boolean enabled) {
        autostartEnabled = enabled;
        AppSettings current = settings;
        if (current != null) {
            settings = current.withAutostart(enabled);
            persistSettingsAsync();
        }
        Platform.runLater(() -> {
            SettingsWindow currentSettings = settingsWindow;
            if (currentSettings != null) {
                currentSettings.setAutostartEnabled(enabled);
            }
        });
    }

    private void applySettings(AppSettings newSettings) {
        AppSettings previous = settings;
        AppSettings applied = AppSettings.copyOf(newSettings);
        if (previous != null) {
            applied = applied.withWindow(previous.windowX(), previous.windowY(), previous.windowWidth(), previous.windowHeight());
            if (applied.installPath() == null && previous.installPath() != null) {
                applied = applied.withInstallPath(previous.installPath());
            }
        }
        settings = applied;

        NetworkSampler currentSampler = sampler;
        if (currentSampler != null) {
            currentSampler.setInterval(Duration.ofSeconds(applied.sampleIntervalSeconds()));
            try {
                currentSampler.setAdapterFilter(new AdapterFilter(applied.adapterExclusions()));
            } catch (PatternSyntaxException exception) {
                System.err.println("Invalid adapter exclude regex: " + exception.getMessage());
            }
        }

        Stage stage = window;
        if (stage != null) {
            stage.setAlwaysOnTop(applied.alwaysOnTop());
        }

        DashboardView currentDashboard = dashboard;
        if (currentDashboard != null) {
            currentDashboard.setPackageSizeBytes(applied.packageSizeBytes());
        }
        BillingCycleWindow currentBilling = billingWindow;
        if (currentBilling != null) {
            currentBilling.setCycleStartDay(applied.cycleStartDay());
        }

        applyTheme(applied.theme());
        if (applied.theme() == AppSettings.ThemeMode.SYSTEM) {
            resolveSystemDarkAsync();
        }

        if (applied.autostart() != autostartEnabled) {
            boolean desired = applied.autostart();
            ExecutorService executor = ioExecutor;
            if (executor != null) {
                executor.execute(() -> {
                    try {
                        Autostart.setEnabled(desired);
                        Platform.runLater(() -> {
                            autostartEnabled = desired;
                            TrayManager currentTray = tray;
                            if (currentTray != null) {
                                currentTray.setAutostartEnabled(desired);
                            }
                        });
                    } catch (Exception exception) {
                        System.err.println("Failed to update autostart: " + exception.getMessage());
                        Platform.runLater(() -> {
                            AppSettings current = settings;
                            if (current != null) {
                                settings = current.withAutostart(autostartEnabled);
                            }
                            SettingsWindow currentSettings = settingsWindow;
                            if (currentSettings != null) {
                                currentSettings.setAutostartEnabled(autostartEnabled);
                                currentSettings.setStatus("Autostart update failed: " + exception.getMessage());
                            }
                            persistSettingsAsync();
                        });
                    }
                });
            }
        }

        persistSettingsAsync();
    }

    private void applyTheme(AppSettings.ThemeMode mode) {
        boolean dark = Theme.resolveDark(mode, systemDark);
        DashboardView view = dashboard;
        if (view != null) {
            view.setThemeDark(dark);
        }
        HistoryWindow history = historyWindow;
        if (history != null) {
            history.setThemeDark(dark);
        }
        BillingCycleWindow billing = billingWindow;
        if (billing != null) {
            billing.setThemeDark(dark);
        }
        SettingsWindow currentSettings = settingsWindow;
        if (currentSettings != null) {
            currentSettings.setThemeDark(dark);
        }
    }

    private void resolveSystemDarkAsync() {
        if (systemDarkResolved || systemDarkPending) {
            return;
        }
        ExecutorService executor = ioExecutor;
        if (executor == null) {
            return;
        }
        systemDarkPending = true;
        executor.execute(() -> {
            boolean dark = Theme.detectSystemDark();
            systemDark = dark;
            systemDarkResolved = true;
            systemDarkPending = false;
            Platform.runLater(() -> {
                AppSettings current = settings;
                if (current != null) {
                    applyTheme(current.theme());
                }
            });
        });
    }

    private void resetAllData() {
        ExecutorService executor = ioExecutor;
        if (executor == null) {
            return;
        }
        executor.execute(() -> {
            try {
                usageStore.resetAllData();
                synchronized (this) {
                    liveOffPeakBytes.set(0);
                    livePeakBytes.set(0);
                    liveCycleBytes.set(0);
                }
                Platform.runLater(() -> {
                    DashboardView view = dashboard;
                    if (view != null) {
                        view.updateToday(LocalDate.now(), 0, 0, 0);
                    }
                    updateTrayTooltip(0, 0);
                    SettingsWindow currentSettings = settingsWindow;
                    if (currentSettings != null) {
                        currentSettings.setStatus("All usage data reset");
                    }
                });
                System.out.println("all usage data reset");
            } catch (Exception exception) {
                System.err.println("Failed to reset data: " + exception.getMessage());
                Platform.runLater(() -> {
                    SettingsWindow currentSettings = settingsWindow;
                    if (currentSettings != null) {
                        currentSettings.setStatus("Reset failed: " + exception.getMessage());
                    }
                });
            }
        });
    }

    private void captureWindowBounds() {
        Stage stage = window;
        AppSettings current = settings;
        if (stage == null || current == null) {
            return;
        }
        settings = current.withWindow(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
    }

    private void persistSettingsAsync() {
        AppSettings snapshot = settings;
        if (snapshot == null) {
            return;
        }
        ExecutorService executor = ioExecutor;
        if (executor == null) {
            persistSettingsSync();
            return;
        }
        executor.execute(() -> {
            try {
                new SettingsStore().save(AppData.directory(), snapshot);
            } catch (Exception exception) {
                System.err.println("Failed to save settings: " + exception.getMessage());
            }
        });
    }

    private void persistSettingsSync() {
        AppSettings snapshot = settings;
        if (snapshot == null) {
            return;
        }
        try {
            new SettingsStore().save(AppData.directory(), snapshot);
        } catch (Exception exception) {
            System.err.println("Failed to save settings: " + exception.getMessage());
        }
    }

    private static String detectInstallPath() {
        String packagedPath = System.getProperty("jpackage.app-path");
        if (packagedPath != null && !packagedPath.isBlank()) {
            return packagedPath;
        }
        String command = ProcessHandle.current().info().command().orElse(null);
        if (command == null || command.isBlank()) {
            return null;
        }
        Path path = Path.of(command);
        Path fileName = path.getFileName();
        if (fileName != null && fileName.toString().equalsIgnoreCase("NetworkUsageWidget.exe")) {
            return command;
        }
        return null;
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
            CycleCalculator.Cycle cycle = CycleCalculator.cycleFor(LocalDate.now(), currentCycleStartDay());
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
