package com.example.netusage.ui;

import com.example.netusage.store.CycleRecord;
import com.example.netusage.store.DailyRecord;
import com.example.netusage.util.CycleCalculator.Cycle;
import com.example.netusage.util.AppIcons;
import com.example.netusage.util.Format;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class BillingCycleWindow {
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ENGLISH);

    public record Snapshot(
            Cycle cycle,
            CycleRecord currentCycle,
            List<DailyRecord> dailyRecords,
            List<CycleRecord> cycles
    ) {
        public Snapshot(Cycle cycle, CycleRecord currentCycle, List<DailyRecord> dailyRecords, List<CycleRecord> cycles) {
            this.cycle = Objects.requireNonNull(cycle, "cycle");
            this.currentCycle = currentCycle;
            this.dailyRecords = List.copyOf(dailyRecords);
            this.cycles = List.copyOf(cycles);
        }
    }

    private final Stage stage;
    private final VBox root;
    private final Label subtitleLabel = new Label("16th 00:00 → 15th 23:59:59 local time");
    private final ObservableList<CycleRecord> items = FXCollections.observableArrayList();
    private final CycleChart chart = new CycleChart();
    private final Label cycleLabel = new Label("Current cycle");
    private final Label cycleRangeLabel = new Label();
    private final Label peakValue = new Label("0.00 GB");
    private final Label offPeakValue = new Label("0.00 GB");
    private final Label totalValue = new Label("0.00 GB");
    private final Label statusLabel = new Label("Loading billing cycle...");
    private final Label errorLabel = new Label();
    private final Supplier<Snapshot> loader;
    private final Executor backgroundExecutor;
    private final Consumer<Throwable> errorHandler;

    public BillingCycleWindow(
            Window owner,
            Supplier<Snapshot> loader,
            Executor backgroundExecutor,
            Consumer<Throwable> errorHandler
    ) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.backgroundExecutor = Objects.requireNonNull(backgroundExecutor, "backgroundExecutor");
        this.errorHandler = Objects.requireNonNull(errorHandler, "errorHandler");

        stage = new Stage();
        stage.getIcons().add(AppIcons.mainIcon());
        stage.setTitle("Billing cycle");
        stage.initOwner(owner);
        stage.initModality(Modality.NONE);
        stage.setMinWidth(940);
        stage.setMinHeight(640);

        Label title = new Label("Billing cycle");
        title.getStyleClass().add("window-title");
        subtitleLabel.getStyleClass().add("window-subtitle");
        VBox heading = new VBox(3, title, subtitleLabel);

        cycleLabel.getStyleClass().add("section-title");
        cycleRangeLabel.getStyleClass().add("meter-caption");
        peakValue.getStyleClass().add("metric-value");
        offPeakValue.getStyleClass().add("metric-value");
        totalValue.getStyleClass().addAll("metric-value", "total-value");

        Region headingSpacer = new Region();
        HBox.setHgrow(headingSpacer, Priority.ALWAYS);
        HBox cycleHeading = new HBox(8, cycleLabel, headingSpacer, cycleRangeLabel);
        cycleHeading.setAlignment(Pos.CENTER_LEFT);

        VBox stats = new VBox(
                7,
                cycleHeading,
                metricRow("Peak (06:00–00:00)", peakValue),
                metricRow("Off-peak (00:00–06:00)", offPeakValue),
                metricRow("Cycle total", totalValue)
        );
        stats.setMaxWidth(Double.MAX_VALUE);
        VBox currentCard = new VBox(12, stats);
        currentCard.getStyleClass().add("card");

        Label chartTitle = new Label("Daily usage in this cycle");
        chartTitle.getStyleClass().add("section-title");
        Label offPeakLegend = new Label("Off-peak");
        offPeakLegend.getStyleClass().add("legend-off-peak");
        Label peakLegend = new Label("Peak");
        peakLegend.getStyleClass().add("legend-peak");
        Region chartSpacer = new Region();
        HBox.setHgrow(chartSpacer, Priority.ALWAYS);
        HBox chartHeading = new HBox(8, chartTitle, chartSpacer, offPeakLegend, peakLegend);
        chartHeading.setAlignment(Pos.CENTER_LEFT);
        VBox chartCard = new VBox(8, chartHeading, chart);
        chartCard.getStyleClass().add("card");
        VBox.setVgrow(chart, Priority.ALWAYS);

        Label tableTitle = new Label("Cycles");
        tableTitle.getStyleClass().add("section-title");
        TableView<CycleRecord> table = buildTable();
        VBox.setVgrow(table, Priority.ALWAYS);

        Button refreshButton = new Button("Refresh");
        refreshButton.getStyleClass().add("action-button");
        refreshButton.setOnAction(event -> load());
        statusLabel.getStyleClass().add("status-text");
        errorLabel.getStyleClass().add("error-label");
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        HBox toolbar = new HBox(8, refreshButton, statusLabel);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        root = new VBox(
                12,
                heading,
                toolbar,
                errorLabel,
                currentCard,
                chartCard,
                tableTitle,
                table
        );
        root.getStyleClass().add("window-root");
        root.setPadding(new Insets(16));
        VBox.setVgrow(chartCard, Priority.ALWAYS);
        VBox.setVgrow(table, Priority.ALWAYS);

        Scene scene = new Scene(root, 1000, 760);
        scene.getStylesheets().add(BillingCycleWindow.class.getResource("/styles/app.css").toExternalForm());
        stage.setScene(scene);
    }

    public void showAndRefresh() {
        if (!stage.isShowing()) {
            stage.show();
        }
        if (stage.isIconified()) {
            stage.setIconified(false);
        }
        stage.toFront();
        stage.requestFocus();
        load();
    }

    public void hide() {
        stage.hide();
    }

    public void setCycleStartDay(int cycleStartDay) {
        String start = ordinal(cycleStartDay);
        String end = cycleStartDay <= 1 ? "last day" : ordinal(cycleStartDay - 1);
        subtitleLabel.setText(start + " 00:00 → " + end + " 23:59:59 local time");
    }

    private static String ordinal(int day) {
        String suffix = switch (day % 100) {
            case 11, 12, 13 -> "th";
            default -> switch (day % 10) {
                case 1 -> "st";
                case 2 -> "nd";
                case 3 -> "rd";
                default -> "th";
            };
        };
        return day + suffix;
    }

    public void setThemeDark(boolean dark) {
        Theme.applyDark(root, dark);
        chart.setDark(dark);
    }

    private TableView<CycleRecord> buildTable() {
        TableView<CycleRecord> table = new TableView<>();
        table.getStyleClass().add("cycles-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("No billing cycles have been recorded yet."));

        TableColumn<CycleRecord, String> cycleColumn = new TableColumn<>("Cycle");
        cycleColumn.setStyle("-fx-alignment: CENTER-LEFT;");
        cycleColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().key()));
        cycleColumn.setPrefWidth(100);

        TableColumn<CycleRecord, String> startColumn = new TableColumn<>("Start");
        startColumn.setStyle("-fx-alignment: CENTER-LEFT;");
        startColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(DATE_FORMAT.format(cell.getValue().startDate())));
        startColumn.setPrefWidth(120);

        TableColumn<CycleRecord, String> endColumn = new TableColumn<>("End");
        endColumn.setStyle("-fx-alignment: CENTER-LEFT;");
        endColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(DATE_FORMAT.format(cell.getValue().endDate())));
        endColumn.setPrefWidth(120);

        TableColumn<CycleRecord, String> offPeakColumn = new TableColumn<>("Off-peak (GB)");
        offPeakColumn.setStyle("-fx-alignment: CENTER-RIGHT;");
        offPeakColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(Format.decimalGigabytes(cell.getValue().offPeakBytes()))
        );
        offPeakColumn.setPrefWidth(120);

        TableColumn<CycleRecord, String> peakColumn = new TableColumn<>("Peak (GB)");
        peakColumn.setStyle("-fx-alignment: CENTER-RIGHT;");
        peakColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(Format.decimalGigabytes(cell.getValue().peakBytes()))
        );
        peakColumn.setPrefWidth(110);

        TableColumn<CycleRecord, String> totalColumn = new TableColumn<>("Total (GB)");
        totalColumn.setStyle("-fx-alignment: CENTER-RIGHT;");
        totalColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(Format.decimalGigabytes(cell.getValue().totalBytes()))
        );
        totalColumn.setPrefWidth(110);

        table.getColumns().addAll(cycleColumn, startColumn, endColumn, offPeakColumn, peakColumn, totalColumn);
        table.getSortOrder().add(cycleColumn);
        cycleColumn.setSortType(TableColumn.SortType.DESCENDING);

        SortedList<CycleRecord> sortedItems = new SortedList<>(items);
        sortedItems.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sortedItems);
        return table;
    }

    private void load() {
        statusLabel.setText("Loading billing cycle...");
        backgroundExecutor.execute(() -> {
            try {
                Snapshot snapshot = loader.get();
                Platform.runLater(() -> applySnapshot(snapshot));
            } catch (RuntimeException exception) {
                Platform.runLater(() -> {
                    statusLabel.setText("Failed to load billing cycle");
                    errorLabel.setText(exception.getMessage() == null
                            ? "Unable to load billing cycle"
                            : exception.getMessage());
                    errorLabel.setVisible(true);
                    errorLabel.setManaged(true);
                    errorHandler.accept(exception);
                });
            }
        });
    }

    private void applySnapshot(Snapshot snapshot) {
        Cycle cycle = snapshot.cycle();
        cycleLabel.setText("Current cycle " + cycle.key());
        cycleRangeLabel.setText(
                DATE_FORMAT.format(cycle.startDate()) + " → " + DATE_FORMAT.format(cycle.endDate())
        );

        CycleRecord current = snapshot.currentCycle();
        long offPeakBytes = current == null ? 0 : current.offPeakBytes();
        long peakBytes = current == null ? 0 : current.peakBytes();
        offPeakValue.setText(Format.gigabytes(offPeakBytes));
        peakValue.setText(Format.gigabytes(peakBytes));
        totalValue.setText(Format.gigabytes(Math.addExact(offPeakBytes, peakBytes)));

        chart.update(snapshot.dailyRecords(), cycle);
        items.setAll(snapshot.cycles());
        statusLabel.setText(
                snapshot.cycles().size() + " cycle(s) · " + snapshot.dailyRecords().size() + " day(s)"
        );
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);
    }

    private static HBox metricRow(String labelText, Label value) {
        Label label = new Label(labelText);
        label.getStyleClass().add("metric-label");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox row = new HBox(8, label, spacer, value);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }
}
