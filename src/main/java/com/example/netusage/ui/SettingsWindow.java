package com.example.netusage.ui;

import com.example.netusage.core.AdapterDiscovery.AdapterInfo;
import com.example.netusage.core.AdapterFilter;
import com.example.netusage.store.AppSettings;
import com.example.netusage.store.AppSettings.ThemeMode;
import com.example.netusage.util.AppIcons;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public final class SettingsWindow {
    private final Stage stage;
    private final VBox root;
    private final Spinner<Integer> intervalSpinner = new Spinner<>();
    private final Spinner<Integer> packageSpinner = new Spinner<>();
    private final Spinner<Integer> cycleDaySpinner = new Spinner<>();
    private final ListView<AdapterInfo> adaptersList = new ListView<>();
    private final ObservableList<AdapterInfo> adapterItems = FXCollections.observableArrayList();
    private final Button excludeAdapterButton = new Button("Exclude selected");
    private final Button includeAdapterButton = new Button("Include selected");
    private final List<String> exclusionPatterns = new ArrayList<>();
    private final Label patternsLabel = new Label();
    private final TextField newExclusionField = new TextField();
    private final CheckBox autostartCheck = new CheckBox("Start with Windows (tray only)");
    private final CheckBox alwaysOnTopCheck = new CheckBox("Always on top (dashboard)");
    private final ComboBox<ThemeMode> themeCombo = new ComboBox<>();
    private final TextField installPathField = new TextField();
    private final Label statusLabel = new Label();
    private final Label errorLabel = new Label();
    private final Consumer<AppSettings> onApply;
    private final Runnable onResetData;
    private final Consumer<Throwable> errorHandler;
    private final Supplier<List<AdapterInfo>> adapterLoader;
    private final Executor backgroundExecutor;

    private AppSettings baseSettings;
    private boolean updating;
    private boolean dark;

    public SettingsWindow(
            Window owner,
            AppSettings initialSettings,
            Supplier<List<AdapterInfo>> adapterLoader,
            Executor backgroundExecutor,
            Consumer<AppSettings> onApply,
            Runnable onResetData,
            Consumer<Throwable> errorHandler
    ) {
        this.adapterLoader = Objects.requireNonNull(adapterLoader, "adapterLoader");
        this.backgroundExecutor = Objects.requireNonNull(backgroundExecutor, "backgroundExecutor");
        this.onApply = Objects.requireNonNull(onApply, "onApply");
        this.onResetData = Objects.requireNonNull(onResetData, "onResetData");
        this.errorHandler = Objects.requireNonNull(errorHandler, "errorHandler");
        this.baseSettings = Objects.requireNonNull(initialSettings, "initialSettings");

        stage = new Stage();
        stage.getIcons().add(AppIcons.mainIcon());
        stage.setTitle("Settings");
        stage.initOwner(owner);
        stage.initModality(Modality.NONE);
        stage.setMinWidth(560);
        stage.setMinHeight(480);
        stage.setResizable(false);

        Label title = new Label("Settings");
        title.getStyleClass().add("window-title");
        VBox heading = new VBox(3, title);

        intervalSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 60, initialSettings.sampleIntervalSeconds()));
        intervalSpinner.setEditable(true);
        intervalSpinner.setPrefWidth(110);
        intervalSpinner.getEditor().setPrefWidth(110);

        Label intervalLabel = new Label("Sample interval (seconds)");
        intervalLabel.getStyleClass().add("field-label");
        HBox intervalRow = new HBox(10, intervalLabel, intervalSpinner);
        intervalRow.setAlignment(Pos.CENTER_LEFT);

        Label adaptersLabel = new Label("Detected network adapters");
        adaptersLabel.getStyleClass().add("field-label");
        adaptersList.setItems(adapterItems);
        adaptersList.setMinHeight(78);
        adaptersList.setPrefHeight(78);
        adaptersList.getStyleClass().add("exclusions-list");
        adaptersList.setPlaceholder(new Label("No adapters detected. Click Refresh adapters."));
        adaptersList.setCellFactory(listView -> new ListCell<>() {
            @Override
            protected void updateItem(AdapterInfo item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : formatAdapter(item));
            }
        });
        adaptersList.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> updateAdapterButtons());

        excludeAdapterButton.getStyleClass().add("action-button");
        excludeAdapterButton.setOnAction(event -> excludeSelectedAdapter());
        includeAdapterButton.getStyleClass().add("action-button");
        includeAdapterButton.setOnAction(event -> includeSelectedAdapter());
        Button refreshAdaptersButton = new Button("Refresh adapters");
        refreshAdaptersButton.getStyleClass().add("action-button");
        refreshAdaptersButton.setOnAction(event -> loadAdapters());

        Button defaultsButton = new Button("Restore defaults");
        defaultsButton.getStyleClass().add("action-button");
        defaultsButton.setOnAction(event -> {
            exclusionPatterns.clear();
            exclusionPatterns.addAll(AdapterFilter.defaultExclusions());
            applyNow();
        });

        newExclusionField.setPromptText("Custom exclude regex, e.g. vpn|virtual");
        HBox.setHgrow(newExclusionField, Priority.ALWAYS);

        Button addPatternButton = new Button("Add pattern");
        addPatternButton.getStyleClass().add("action-button");
        addPatternButton.setOnAction(event -> {
            String value = newExclusionField.getText() == null ? "" : newExclusionField.getText().trim();
            if (value.isEmpty()) {
                showError("Enter an adapter exclude regex.");
                return;
            }
            if (!isValidRegex(value)) {
                showError("Invalid adapter exclude regex: " + value);
                return;
            }
            if (!exclusionPatterns.contains(value)) {
                exclusionPatterns.add(value);
            }
            newExclusionField.clear();
            applyNow();
        });

        HBox patternRow = new HBox(8, newExclusionField, addPatternButton);
        patternRow.setAlignment(Pos.CENTER_LEFT);

        patternsLabel.getStyleClass().add("meter-caption");
        patternsLabel.setWrapText(true);
        patternsLabel.setMaxWidth(Double.MAX_VALUE);

        HBox adapterActions = new HBox(8, excludeAdapterButton, includeAdapterButton, refreshAdaptersButton, defaultsButton);
        adapterActions.setAlignment(Pos.CENTER_LEFT);
        VBox adaptersBox = new VBox(6, adaptersLabel, adaptersList, adapterActions, patternRow, patternsLabel);

        Label themeLabel = new Label("Theme");
        themeLabel.getStyleClass().add("field-label");
        themeCombo.getItems().setAll(ThemeMode.values());
        themeCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(ThemeMode value) {
                return value == null ? "" : value.displayName();
            }

            @Override
            public ThemeMode fromString(String value) {
                return ThemeMode.SYSTEM;
            }
        });
        themeCombo.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(ThemeMode item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : item.displayName());
                setStyle(dark ? "-fx-text-fill: #e8eef7;" : "-fx-text-fill: #253a57;");
            }
        });
        themeCombo.setCellFactory(listView -> new ListCell<>() {
            @Override
            protected void updateItem(ThemeMode item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : item.displayName());
                setStyle(dark ? "-fx-text-fill: #e8eef7;" : "-fx-text-fill: #253a57;");
            }
        });
        themeCombo.setOnShowing(event -> Platform.runLater(() -> Theme.applyDarkToPopups(dark)));

        HBox themeRow = new HBox(10, themeLabel, themeCombo);
        themeRow.setAlignment(Pos.CENTER_LEFT);

        Label installLabel = new Label("Install path");
        installLabel.getStyleClass().add("field-label");
        installPathField.setEditable(false);
        installPathField.setMouseTransparent(false);
        HBox installRow = new HBox(10, installLabel, installPathField);
        installRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(installPathField, Priority.ALWAYS);

        packageSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 10_000, (int) initialSettings.packageSizeGb()));
        packageSpinner.setEditable(true);
        packageSpinner.setPrefWidth(110);
        packageSpinner.getEditor().setPrefWidth(110);
        Label packageLabel = new Label("Package size (GB)");
        packageLabel.getStyleClass().add("field-label");
        HBox packageRow = new HBox(10, packageLabel, packageSpinner);
        packageRow.setAlignment(Pos.CENTER_LEFT);

        cycleDaySpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 28, initialSettings.cycleStartDay()));
        cycleDaySpinner.setEditable(true);
        cycleDaySpinner.setPrefWidth(110);
        cycleDaySpinner.getEditor().setPrefWidth(110);
        Label cycleDayLabel = new Label("Billing cycle starts on day");
        cycleDayLabel.getStyleClass().add("field-label");
        Label cycleHint = new Label("Cycle ends the day before the next start day");
        cycleHint.getStyleClass().add("meter-caption");
        HBox cycleRow = new HBox(10, cycleDayLabel, cycleDaySpinner, cycleHint);
        cycleRow.setAlignment(Pos.CENTER_LEFT);

        Button resetButton = new Button("Reset all data…");
        resetButton.getStyleClass().add("danger-button");
        resetButton.getStyleClass().add("action-button");
        resetButton.setOnAction(event -> confirmReset());

        statusLabel.getStyleClass().add("status-text");
        errorLabel.getStyleClass().add("error-label");
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox resetRow = new HBox(8, resetButton, spacer, statusLabel);
        resetRow.setAlignment(Pos.CENTER_LEFT);

        VBox samplingCard = new VBox(8, sectionTitle("Sampling"), intervalRow, adaptersBox);
        samplingCard.getStyleClass().add("card");

        VBox appearanceCard = new VBox(8, sectionTitle("Appearance & startup"), themeRow, autostartCheck, alwaysOnTopCheck, installRow, sectionTitle("Plan & billing"), packageRow, cycleRow);
        appearanceCard.getStyleClass().add("card");

        VBox dataCard = new VBox(8, sectionTitle("Data"), resetRow);
        dataCard.getStyleClass().add("card");

        root = new VBox(10, heading, errorLabel, samplingCard, appearanceCard, dataCard);
        root.getStyleClass().add("window-root");
        root.setPadding(new Insets(12));

        Scene scene = new Scene(root, 660, 720);
        scene.getStylesheets().add(SettingsWindow.class.getResource("/styles/app.css").toExternalForm());
        stage.setScene(scene);
        stage.sizeToScene();
        Platform.runLater(() -> {
            stage.sizeToScene();
            root.applyCss();
            double decorations = stage.getHeight() - scene.getHeight();
            stage.setHeight(root.prefHeight(scene.getWidth()) + decorations + 28);
            javafx.geometry.Rectangle2D bounds = javafx.stage.Screen.getPrimary().getVisualBounds();
            double maxHeight = bounds.getHeight() - 24;
            if (stage.getHeight() > maxHeight) {
                stage.setHeight(maxHeight);
            }
            if (stage.getY() + stage.getHeight() > bounds.getMaxY()) {
                stage.setY(Math.max(bounds.getMinY(), bounds.getMaxY() - stage.getHeight()));
            }
            if (stage.getY() < bounds.getMinY()) {
                stage.setY(bounds.getMinY());
            }
            if (stage.getX() + stage.getWidth() > bounds.getMaxX()) {
                stage.setX(Math.max(bounds.getMinX(), bounds.getMaxX() - stage.getWidth()));
            }
        });

        intervalSpinner.valueProperty().addListener((observable, oldValue, newValue) -> applyNow());
        intervalSpinner.getEditor().focusedProperty().addListener((observable, wasFocused, isFocused) -> {
            if (wasFocused && !isFocused && !updating) {
                commitSpinnerEditor();
            }
        });
        packageSpinner.valueProperty().addListener((observable, oldValue, newValue) -> applyNow());
        packageSpinner.getEditor().focusedProperty().addListener((observable, wasFocused, isFocused) -> {
            if (wasFocused && !isFocused && !updating) {
                commitSpinnerEditor(packageSpinner, 1, 10_000);
            }
        });
        cycleDaySpinner.valueProperty().addListener((observable, oldValue, newValue) -> applyNow());
        cycleDaySpinner.getEditor().focusedProperty().addListener((observable, wasFocused, isFocused) -> {
            if (wasFocused && !isFocused && !updating) {
                commitSpinnerEditor(cycleDaySpinner, 1, 28);
            }
        });
        autostartCheck.selectedProperty().addListener((observable, oldValue, newValue) -> applyNow());
        alwaysOnTopCheck.selectedProperty().addListener((observable, oldValue, newValue) -> applyNow());
        themeCombo.valueProperty().addListener((observable, oldValue, newValue) -> applyNow());

        refresh(initialSettings);
    }

    public void showAndRefresh(AppSettings settings) {
        refresh(settings);
        if (!stage.isShowing()) {
            stage.show();
        }
        if (stage.isIconified()) {
            stage.setIconified(false);
        }
        stage.toFront();
        stage.requestFocus();
        loadAdapters();
    }

    public void hide() {
        stage.hide();
    }

    public void setThemeDark(boolean dark) {
        this.dark = dark;
        Theme.applyDark(root, dark);
    }

    public void setAutostartEnabled(boolean enabled) {
        updating = true;
        try {
            autostartCheck.setSelected(enabled);
        } finally {
            updating = false;
        }
    }

    public void setStatus(String text) {
        statusLabel.setText(text == null ? "" : text);
    }

    public void refresh(AppSettings settings) {
        Objects.requireNonNull(settings, "settings");
        baseSettings = AppSettings.copyOf(settings);
        updating = true;
        try {
            intervalSpinner.getValueFactory().setValue(settings.sampleIntervalSeconds());
            packageSpinner.getValueFactory().setValue((int) settings.packageSizeGb());
            cycleDaySpinner.getValueFactory().setValue(settings.cycleStartDay());
            exclusionPatterns.clear();
            exclusionPatterns.addAll(settings.adapterExclusions());
            updatePatternsLabel();
            autostartCheck.setSelected(settings.autostart());
            alwaysOnTopCheck.setSelected(settings.alwaysOnTop());
            themeCombo.setValue(settings.theme());
            installPathField.setText(settings.installPath() == null ? "Not set (running unpackaged)" : settings.installPath());
        } finally {
            updating = false;
        }
    }

    private void loadAdapters() {
        statusLabel.setText("Loading adapters...");
        backgroundExecutor.execute(() -> {
            try {
                List<AdapterInfo> adapters = adapterLoader.get();
                Platform.runLater(() -> {
                    adapterItems.setAll(adapters);
                    updateAdapterButtons();
                    statusLabel.setText(adapters.size() + " adapter(s) detected");
                });
            } catch (RuntimeException exception) {
                Platform.runLater(() -> {
                    statusLabel.setText("Failed to load adapters");
                    errorHandler.accept(exception);
                });
            }
        });
    }

    private String formatAdapter(AdapterInfo info) {
        String description = info.description() == null || info.description().isBlank()
                ? ""
                : " — " + info.description();
        return info.name() + description + (isExcluded(info) ? " (excluded)" : " (included)");
    }

    private boolean isExcluded(AdapterInfo info) {
        return info != null && !new AdapterFilter(exclusionPatterns).isIncluded(info.name(), info.description());
    }

    private void updatePatternsLabel() {
        patternsLabel.setText(exclusionPatterns.isEmpty()
                ? "Excluded patterns: none"
                : "Excluded patterns: " + String.join(", ", exclusionPatterns));
    }

    private void updateAdapterButtons() {
        AdapterInfo selected = adaptersList.getSelectionModel().getSelectedItem();
        boolean excluded = isExcluded(selected);
        excludeAdapterButton.setDisable(selected == null || excluded);
        includeAdapterButton.setDisable(selected == null || !excluded);
    }

    private void refreshAdapterItems() {
        int selectedIndex = adaptersList.getSelectionModel().getSelectedIndex();
        List<AdapterInfo> current = new ArrayList<>(adapterItems);
        adapterItems.setAll(current);
        if (selectedIndex >= 0 && selectedIndex < adapterItems.size()) {
            adaptersList.getSelectionModel().select(selectedIndex);
        }
        updateAdapterButtons();
    }

    private void excludeSelectedAdapter() {
        AdapterInfo selected = adaptersList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        String pattern = selected.name();
        if (pattern.isBlank() || exclusionPatterns.contains(pattern)) {
            return;
        }
        exclusionPatterns.add(pattern);
        applyNow();
    }

    private void includeSelectedAdapter() {
        AdapterInfo selected = adaptersList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        String name = selected.name();
        exclusionPatterns.removeIf(pattern -> pattern.equals(name) || pattern.equals(Pattern.quote(name)));
        applyNow();
    }

    private AppSettings currentSettings() {
        Integer interval = intervalSpinner.getValue();
        int intervalValue = interval == null ? baseSettings.sampleIntervalSeconds() : interval;
        ThemeMode theme = themeCombo.getValue() == null ? baseSettings.theme() : themeCombo.getValue();
        List<String> exclusions = new ArrayList<>(exclusionPatterns);
        Integer packageValue = packageSpinner.getValue();
        long packageGb = packageValue == null ? baseSettings.packageSizeGb() : packageValue.longValue();
        Integer cycleValue = cycleDaySpinner.getValue();
        int cycleDay = cycleValue == null ? baseSettings.cycleStartDay() : cycleValue;
        return new AppSettings(
                intervalValue,
                exclusions,
                autostartCheck.isSelected(),
                alwaysOnTopCheck.isSelected(),
                theme,
                baseSettings.installPath(),
                baseSettings.windowX(),
                baseSettings.windowY(),
                baseSettings.windowWidth(),
                baseSettings.windowHeight(),
                packageGb,
                cycleDay
        );
    }

    private void applyNow() {
        if (updating) {
            return;
        }
        hideError();
        AppSettings settings = currentSettings();
        baseSettings = AppSettings.copyOf(settings);
        try {
            onApply.accept(settings);
            statusLabel.setText("Applied");
            updatePatternsLabel();
            refreshAdapterItems();
        } catch (RuntimeException exception) {
            showError(exception.getMessage() == null ? "Unable to apply settings" : exception.getMessage());
            errorHandler.accept(exception);
        }
    }

    private void commitSpinnerEditor() {
        commitSpinnerEditor(intervalSpinner, 1, 60);
    }

    private void commitSpinnerEditor(Spinner<Integer> spinner, int min, int max) {
        String text = spinner.getEditor().getText();
        if (text == null || text.isBlank()) {
            return;
        }
        try {
            int value = Integer.parseInt(text.trim());
            spinner.getValueFactory().setValue(Math.min(max, Math.max(min, value)));
        } catch (NumberFormatException ignored) {
            spinner.getEditor().setText(String.valueOf(spinner.getValue()));
        }
    }

    private void confirmReset() {
        Alert first = new Alert(
                Alert.AlertType.CONFIRMATION,
                "Reset all daily and billing-cycle data? Settings will be kept.",
                ButtonType.YES,
                ButtonType.NO
        );
        first.setTitle("Reset all data");
        first.setHeaderText("Reset all data?");
        first.initOwner(stage);
        if (first.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) {
            return;
        }

        Alert second = new Alert(
                Alert.AlertType.CONFIRMATION,
                "This permanently deletes all usage history. This cannot be undone.",
                ButtonType.YES,
                ButtonType.NO
        );
        second.setTitle("Reset all data");
        second.setHeaderText("Are you sure?");
        second.initOwner(stage);
        if (second.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) {
            return;
        }

        try {
            onResetData.run();
            statusLabel.setText("Resetting data...");
        } catch (RuntimeException exception) {
            showError(exception.getMessage() == null ? "Unable to reset data" : exception.getMessage());
            errorHandler.accept(exception);
        }
    }

    private static boolean isValidRegex(String value) {
        try {
            Pattern.compile(value, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            return true;
        } catch (PatternSyntaxException exception) {
            return false;
        }
    }

    private void showError(String message) {
        errorLabel.setText(message);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }

    private void hideError() {
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);
    }

    private static Label sectionTitle(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("section-title");
        return label;
    }
}
