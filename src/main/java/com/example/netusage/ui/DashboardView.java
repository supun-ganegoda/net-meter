package com.example.netusage.ui;

import com.example.netusage.store.DailyRecord;
import com.example.netusage.util.Format;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.util.Duration;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class DashboardView extends VBox {
    private static final DateTimeFormatter CLOCK_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH);
    private static final long DEFAULT_PLAN_LIMIT_BYTES = 85_000_000_000L;

    private final Label clockLabel = new Label();
    private final Label statusLabel = new Label("Tracking");
    private final Circle statusDot = new Circle(4);
    private final Label peakValue = new Label("0.00 GB");
    private final Label offPeakValue = new Label("0.00 GB");
    private final Label totalValue = new Label("0.00 GB");
    private final Meter meter = new Meter();
    private final Label meterPlanLabel = new Label(Format.gigabytes(DEFAULT_PLAN_LIMIT_BYTES) + " plan");
    private long planLimitBytes = DEFAULT_PLAN_LIMIT_BYTES;
    private final Label meterUsedLabel = new Label("0.00 GB used");
    private final Sparkline sparkline = new Sparkline();
    private final Button historyButton = new Button("History…");
    private final Button billingButton = new Button("Billing cycle…");
    private final Button settingsButton = new Button("Settings…");
    private final Button quitButton = new Button("Quit");
    private final Timeline clock;

    private LocalDate currentDate;
    private long offPeakBytes;
    private long peakBytes;
    private long cycleUsedBytes;
    private List<DailyRecord> weekRecords;

    public DashboardView(
            LocalDate today,
            long offPeakBytes,
            long peakBytes,
            long cycleUsedBytes,
            List<DailyRecord> weekRecords
    ) {
        this.currentDate = Objects.requireNonNull(today, "today");
        this.offPeakBytes = Math.max(0, offPeakBytes);
        this.peakBytes = Math.max(0, peakBytes);
        this.cycleUsedBytes = Math.max(0, cycleUsedBytes);
        this.weekRecords = List.copyOf(weekRecords);

        getStyleClass().add("dashboard");
        setPadding(new Insets(18));
        setSpacing(14);
        setFillWidth(true);
        setMaxWidth(420);

        getChildren().addAll(
                buildHeader(),
                buildTodayCard(),
                buildSparklineCard(),
                buildActions()
        );

        refresh();
        setTracking(true);

        clock = new Timeline(new KeyFrame(Duration.seconds(1), event -> updateClock()));
        clock.setCycleCount(Animation.INDEFINITE);
        updateClock();
        clock.play();
    }

    public void updateToday(LocalDate date, long offPeakBytes, long peakBytes, long cycleUsedBytes) {
        this.currentDate = Objects.requireNonNull(date, "date");
        this.offPeakBytes = Math.max(0, offPeakBytes);
        this.peakBytes = Math.max(0, peakBytes);
        this.cycleUsedBytes = Math.max(0, cycleUsedBytes);
        refresh();
    }

    public void setPackageSizeBytes(long bytes) {
        planLimitBytes = Math.max(1_000_000_000L, bytes);
        meterPlanLabel.setText(Format.gigabytes(planLimitBytes) + " plan");
        refresh();
    }

    public long packageSizeBytes() {
        return planLimitBytes;
    }

    public void setThemeDark(boolean dark) {
        Theme.applyDark(this, dark);
        meter.setDark(dark);
        sparkline.setDark(dark);
    }

    public void setTracking(boolean tracking) {
        statusLabel.setText(tracking ? "Tracking" : "Paused");
        statusDot.getStyleClass().removeAll("status-tracking", "status-paused");
        statusDot.getStyleClass().add(tracking ? "status-tracking" : "status-paused");
    }

    public void setActions(Runnable history, Runnable billing, Runnable settings, Runnable quit) {
        configure(historyButton, history);
        configure(billingButton, billing);
        configure(settingsButton, settings);
        configure(quitButton, quit);
    }

    public void dispose() {
        clock.stop();
    }

    private Region buildHeader() {
        Label title = new Label("Network Usage");
        title.getStyleClass().add("dashboard-title");

        statusLabel.getStyleClass().add("status-label");
        HBox status = new HBox(6, statusDot, statusLabel);
        status.setAlignment(Pos.CENTER_RIGHT);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox titleRow = new HBox(8, title, spacer, status);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        clockLabel.getStyleClass().add("dashboard-clock");

        VBox header = new VBox(4, titleRow, clockLabel);
        header.getStyleClass().add("dashboard-header");
        return header;
    }

    private Region buildTodayCard() {
        Label cardTitle = new Label("Today");
        cardTitle.getStyleClass().add("card-title");

        peakValue.getStyleClass().add("metric-value");
        offPeakValue.getStyleClass().add("metric-value");
        totalValue.getStyleClass().addAll("metric-value", "total-value");

        VBox stats = new VBox(
                7,
                cardTitle,
                metricRow("Peak (06:00–00:00)", peakValue),
                metricRow("Off-peak (00:00–06:00)", offPeakValue),
                metricRow("Total today", totalValue)
        );
        stats.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(stats, Priority.ALWAYS);

        meterPlanLabel.getStyleClass().add("meter-caption");
        meterUsedLabel.getStyleClass().add("meter-caption");
        VBox meterBox = new VBox(2, meter, meterPlanLabel, meterUsedLabel);
        meterBox.setAlignment(Pos.CENTER);
        meterBox.setMinWidth(122);

        HBox card = new HBox(12, stats, meterBox);
        card.getStyleClass().add("card");
        card.setAlignment(Pos.CENTER_LEFT);
        return card;
    }

    private Region buildSparklineCard() {
        Label title = new Label("Last 7 days");
        title.getStyleClass().add("section-title");

        Label offPeakLegend = new Label("Off-peak");
        offPeakLegend.getStyleClass().add("legend-off-peak");
        Label peakLegend = new Label("Peak");
        peakLegend.getStyleClass().add("legend-peak");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox heading = new HBox(8, title, spacer, offPeakLegend, peakLegend);
        heading.setAlignment(Pos.CENTER_LEFT);

        sparkline.setMaxWidth(Double.MAX_VALUE);

        VBox card = new VBox(8, heading, sparkline);
        card.getStyleClass().add("card");
        return card;
    }

    private Region buildActions() {
        styleActionButton(historyButton);
        styleActionButton(billingButton);
        styleActionButton(settingsButton);
        styleActionButton(quitButton);
        quitButton.getStyleClass().add("danger-button");

        GridPane actions = new GridPane();
        actions.getStyleClass().add("actions");
        actions.setHgap(8);
        actions.setVgap(8);

        ColumnConstraints firstColumn = new ColumnConstraints();
        firstColumn.setPercentWidth(50);
        ColumnConstraints secondColumn = new ColumnConstraints();
        secondColumn.setPercentWidth(50);
        actions.getColumnConstraints().addAll(firstColumn, secondColumn);

        actions.add(historyButton, 0, 0);
        actions.add(billingButton, 1, 0);
        actions.add(settingsButton, 0, 1);
        actions.add(quitButton, 1, 1);

        for (Button button : List.of(historyButton, billingButton, settingsButton, quitButton)) {
            button.setMaxWidth(Double.MAX_VALUE);
            GridPane.setHgrow(button, Priority.ALWAYS);
        }
        return actions;
    }

    private HBox metricRow(String labelText, Label value) {
        Label label = new Label(labelText);
        label.getStyleClass().add("metric-label");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox row = new HBox(8, label, spacer, value);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private void refresh() {
        peakValue.setText(Format.gigabytes(peakBytes));
        offPeakValue.setText(Format.gigabytes(offPeakBytes));

        long totalBytes = Math.addExact(offPeakBytes, peakBytes);
        totalValue.setText(Format.gigabytes(totalBytes));

        meter.setUsage(cycleUsedBytes, planLimitBytes);
        meterUsedLabel.setText(Format.gigabytes(cycleUsedBytes) + " used");

        List<DailyRecord> window = weekInWindow();
        sparkline.update(window, currentDate);
    }

    private List<DailyRecord> weekInWindow() {
        LocalDate from = currentDate.minusDays(6);
        List<DailyRecord> window = new ArrayList<>();
        for (DailyRecord record : weekRecords) {
            if (!record.date().isBefore(from) && record.date().isBefore(currentDate)) {
                window.add(record);
            }
        }
        window.add(new DailyRecord(currentDate, offPeakBytes, peakBytes, null, null));
        return window;
    }

    private void updateClock() {
        clockLabel.setText(LocalDateTime.now().format(CLOCK_FORMAT));
    }

    private static void styleActionButton(Button button) {
        button.getStyleClass().add("action-button");
    }

    private static void configure(Button button, Runnable action) {
        button.setDisable(action == null);
        button.setOnAction(action == null ? null : event -> action.run());
    }
}
