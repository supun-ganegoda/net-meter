package com.example.netusage;

import com.example.netusage.core.AdapterFilter;
import com.example.netusage.core.NetworkSampler;
import com.example.netusage.store.UsageStore;
import com.example.netusage.util.AppData;
import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Locale;

public class App extends Application {
    private volatile UsageStore usageStore;
    private volatile NetworkSampler sampler;
    private volatile boolean rebootedSinceLastRun;

    @Override
    public void init() throws Exception {
        usageStore = UsageStore.open(AppData.directory());
        rebootedSinceLastRun = usageStore.detectRebootSinceLastRun();

        usageStore.findDaily(LocalDate.now()).ifPresent(record -> System.out.printf(
                Locale.ENGLISH,
                "persisted today offPeakBytes=%d peakBytes=%d%n",
                record.offPeakBytes(),
                record.peakBytes()
        ));
    }

    @Override
    public void start(Stage stage) {
        Label title = new Label("Network Usage Widget");
        title.getStyleClass().add("app-title");

        Label subtitle = new Label("Phase 3 · Persistence");
        subtitle.getStyleClass().add("app-subtitle");

        VBox root = new VBox(8, title, subtitle);
        root.getStyleClass().add("app-root");
        root.setAlignment(Pos.CENTER);
        root.setPadding(new Insets(24));

        Scene scene = new Scene(root, 360, 220);
        scene.getStylesheets().add(getClass().getResource("/styles/app.css").toExternalForm());

        stage.setTitle("Network Usage Widget");
        stage.setScene(scene);
        stage.setResizable(false);
        stage.show();

        sampler = new NetworkSampler(Duration.ofSeconds(5), AdapterFilter.defaults(), usageStore::recordSample);
        if (rebootedSinceLastRun) {
            sampler.resetCounters();
            System.out.println("reboot detected; in-memory counters reset");
        }
        sampler.start();
    }

    @Override
    public void stop() {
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

    public static void main(String[] args) {
        launch(args);
    }
}
