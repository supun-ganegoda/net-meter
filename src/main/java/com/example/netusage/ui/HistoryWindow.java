package com.example.netusage.ui;

import com.example.netusage.store.DailyRecord;
import com.example.netusage.util.AppIcons;
import com.example.netusage.util.Format;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class HistoryWindow {
    private static final DateTimeFormatter SEEN_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH);

    private final Stage stage;
    private final VBox root;
    private final ObservableList<DailyRecord> items = FXCollections.observableArrayList();
    private final FilteredList<DailyRecord> filteredItems = new FilteredList<>(items);
    private final DatePicker fromDate = new DatePicker();
    private final DatePicker toDate = new DatePicker();
    private final Label statusLabel = new Label("Loading history...");
    private final Label rangeError = new Label();
    private final Supplier<List<DailyRecord>> loader;
    private final Executor backgroundExecutor;
    private final Consumer<Throwable> errorHandler;

    public HistoryWindow(
            Window owner,
            Supplier<List<DailyRecord>> loader,
            Executor backgroundExecutor,
            Consumer<Throwable> errorHandler
    ) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.backgroundExecutor = Objects.requireNonNull(backgroundExecutor, "backgroundExecutor");
        this.errorHandler = Objects.requireNonNull(errorHandler, "errorHandler");

        stage = new Stage();
        stage.getIcons().add(AppIcons.mainIcon());
        stage.setTitle("History");
        stage.initOwner(owner);
        stage.initModality(Modality.NONE);
        stage.setMinWidth(820);
        stage.setMinHeight(480);

        TableView<DailyRecord> table = buildTable();

        Label title = new Label("Daily history");
        title.getStyleClass().add("window-title");
        Label subtitle = new Label("Off-peak and peak usage by day");
        subtitle.getStyleClass().add("window-subtitle");
        VBox heading = new VBox(3, title, subtitle);

        fromDate.setOnShowing(event -> javafx.application.Platform.runLater(this::applyDatePopupThemes));
        toDate.setOnShowing(event -> javafx.application.Platform.runLater(this::applyDatePopupThemes));

        fromDate.valueProperty().addListener((observable, oldValue, newValue) -> applyFilter());
        toDate.valueProperty().addListener((observable, oldValue, newValue) -> applyFilter());

        Button applyButton = new Button("Apply");
        applyButton.getStyleClass().add("action-button");
        applyButton.setOnAction(event -> {
            commitDateInputs();
            applyFilter();
        });

        Button refreshButton = new Button("Refresh");
        refreshButton.getStyleClass().add("action-button");
        refreshButton.setOnAction(event -> load());

        Button clearButton = new Button("Clear range");
        clearButton.getStyleClass().add("action-button");
        clearButton.setOnAction(event -> {
            fromDate.setValue(null);
            toDate.setValue(null);
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox filters = new HBox(
                8,
                labeledField("From", fromDate),
                labeledField("To", toDate),
                applyButton,
                clearButton,
                refreshButton,
                spacer,
                statusLabel
        );
        filters.setAlignment(Pos.BOTTOM_LEFT);
        filters.getStyleClass().add("filters");

        statusLabel.getStyleClass().add("status-text");
        rangeError.getStyleClass().add("error-label");
        rangeError.setVisible(false);
        rangeError.setManaged(false);

        root = new VBox(12, heading, filters, rangeError, table);
        root.getStyleClass().add("window-root");
        root.setPadding(new Insets(16));
        VBox.setVgrow(table, Priority.ALWAYS);

        Scene scene = new Scene(root, 940, 560);
        scene.getStylesheets().add(HistoryWindow.class.getResource("/styles/app.css").toExternalForm());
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

    private boolean dark;

    public void setThemeDark(boolean dark) {
        this.dark = dark;
        Theme.applyDark(root, dark);
        applyDatePopupThemes();
    }

    private void applyDatePopupThemes() {
        Theme.applyDarkToPopups(dark);
        Theme.applyDarkToPopupsDelayed(dark);
    }

    private TableView<DailyRecord> buildTable() {
        TableView<DailyRecord> table = new TableView<>();
        table.getStyleClass().add("history-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("No daily usage has been recorded yet."));

        TableColumn<DailyRecord, LocalDate> dateColumn = new TableColumn<>("Date");
        dateColumn.setStyle("-fx-alignment: CENTER-RIGHT;");
        dateColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().date()));
        dateColumn.setPrefWidth(110);

        TableColumn<DailyRecord, String> offPeakColumn = new TableColumn<>("Off-peak (GB)");
        offPeakColumn.setStyle("-fx-alignment: CENTER-RIGHT;");
        offPeakColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(Format.decimalGigabytes(cell.getValue().offPeakBytes())));
        offPeakColumn.setPrefWidth(105);

        TableColumn<DailyRecord, String> peakColumn = new TableColumn<>("Peak (GB)");
        peakColumn.setStyle("-fx-alignment: CENTER-RIGHT;");
        peakColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(Format.decimalGigabytes(cell.getValue().peakBytes())));
        peakColumn.setPrefWidth(95);

        TableColumn<DailyRecord, String> totalColumn = new TableColumn<>("Total (GB)");
        totalColumn.setStyle("-fx-alignment: CENTER-RIGHT;");
        totalColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(Format.decimalGigabytes(cell.getValue().totalBytes())));
        totalColumn.setPrefWidth(95);

        TableColumn<DailyRecord, String> firstSeenColumn = new TableColumn<>("First seen");
        firstSeenColumn.setStyle("-fx-alignment: CENTER-RIGHT;");
        firstSeenColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(formatSeen(cell.getValue().firstSeen())));
        firstSeenColumn.setPrefWidth(160);

        TableColumn<DailyRecord, String> lastSeenColumn = new TableColumn<>("Last seen");
        lastSeenColumn.setStyle("-fx-alignment: CENTER-RIGHT;");
        lastSeenColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(formatSeen(cell.getValue().lastSeen())));
        lastSeenColumn.setPrefWidth(160);

        table.getColumns().add(dateColumn);
        table.getColumns().add(offPeakColumn);
        table.getColumns().add(peakColumn);
        table.getColumns().add(totalColumn);
        table.getColumns().add(firstSeenColumn);
        table.getColumns().add(lastSeenColumn);
        table.getSortOrder().add(dateColumn);
        dateColumn.setSortType(TableColumn.SortType.DESCENDING);

        SortedList<DailyRecord> sortedItems = new SortedList<>(filteredItems);
        sortedItems.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sortedItems);
        return table;
    }

    private void load() {
        statusLabel.setText("Loading history...");
        backgroundExecutor.execute(() -> {
            try {
                List<DailyRecord> records = loader.get();
                javafx.application.Platform.runLater(() -> {
                    items.setAll(records);
                    applyFilter();
                });
            } catch (RuntimeException exception) {
                javafx.application.Platform.runLater(() -> {
                    statusLabel.setText("Failed to load history");
                    showError(exception);
                });
            }
        });
    }

    private void commitDateInputs() {
        commitDateInput(fromDate);
        commitDateInput(toDate);
    }

    private static void commitDateInput(DatePicker picker) {
        String text = picker.getEditor().getText();
        if (text == null || text.isBlank()) {
            return;
        }
        try {
            picker.setValue(picker.getConverter().fromString(text));
        } catch (RuntimeException ignored) {
        }
    }

    private void applyFilter() {
        LocalDate from = fromDate.getValue();
        LocalDate to = toDate.getValue();

        if (from != null && to != null && from.isAfter(to)) {
            filteredItems.setPredicate(record -> false);
            rangeError.setText("From date must be on or before To date.");
            rangeError.setVisible(true);
            rangeError.setManaged(true);
            statusLabel.setText("0 of " + items.size() + " day(s)");
            return;
        }

        rangeError.setVisible(false);
        rangeError.setManaged(false);
        filteredItems.setPredicate(record -> !record.date().isBefore(fromOrMin(from)) && !record.date().isAfter(toOrMax(to)));
        statusLabel.setText(filteredItems.size() + " of " + items.size() + " day(s)");
    }

    private static LocalDate fromOrMin(LocalDate date) {
        return date == null ? LocalDate.MIN : date;
    }

    private static LocalDate toOrMax(LocalDate date) {
        return date == null ? LocalDate.MAX : date;
    }

    private static VBox labeledField(String labelText, DatePicker picker) {
        Label label = new Label(labelText);
        label.getStyleClass().add("field-label");
        picker.setPrefWidth(150);
        VBox box = new VBox(4, label, picker);
        box.getStyleClass().add("field");
        return box;
    }

    private static String formatSeen(LocalDateTime time) {
        return time == null ? "-" : SEEN_FORMAT.format(time);
    }

    private void showError(RuntimeException exception) {
        errorHandler.accept(exception);
    }
}
