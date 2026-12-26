package com.example.netusage.ui;

import com.example.netusage.store.DailyRecord;
import com.example.netusage.util.CycleCalculator.Cycle;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class CycleChart extends Region {
    private static final Color OFF_PEAK = Color.web("#60a5fa");
    private static final Color PEAK = Color.web("#f97316");
    private static final Color EMPTY = Color.web("#e6edf6");
    private static final Color LABEL = Color.web("#8796aa");
    private static final Color TODAY = Color.web("#2563eb");
    private static final Color BASELINE = Color.web("#edf2f8");

    private static final Color EMPTY_DARK = Color.web("#2a3648");
    private static final Color LABEL_DARK = Color.web("#8fa1b8");
    private static final Color BASELINE_DARK = Color.web("#2b3a52");

    private final Canvas canvas = new Canvas();
    private List<DailyRecord> records = List.of();
    private Cycle cycle;
    private boolean dark;

    public CycleChart() {
        getChildren().add(canvas);
        setMinHeight(180);
        setPrefHeight(230);
        setMaxHeight(Double.MAX_VALUE);
        setMaxWidth(Double.MAX_VALUE);
    }

    public void update(List<DailyRecord> records, Cycle cycle) {
        this.records = List.copyOf(records);
        this.cycle = cycle;
        draw();
    }

    public void setDark(boolean dark) {
        this.dark = dark;
        draw();
    }

    @Override
    protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        draw();
    }

    private void draw() {
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        if (cycle == null || width <= 0 || height <= 0) {
            return;
        }

        int days = (int) (ChronoUnit.DAYS.between(cycle.startDate(), cycle.endDate()) + 1);
        if (days <= 0) {
            return;
        }

        GraphicsContext graphics = canvas.getGraphicsContext2D();
        graphics.clearRect(0, 0, width, height);

        double left = 8;
        double right = 8;
        double top = 8;
        double bottom = 24;
        double chartWidth = width - left - right;
        double chartHeight = height - top - bottom;
        double baseline = height - bottom;

        graphics.setStroke(dark ? BASELINE_DARK : BASELINE);
        graphics.setLineWidth(1);
        graphics.strokeLine(left, baseline, width - right, baseline);

        Map<LocalDate, DailyRecord> byDate = new HashMap<>();
        for (DailyRecord record : records) {
            byDate.put(record.date(), record);
        }

        long maximum = 1;
        for (int index = 0; index < days; index++) {
            DailyRecord record = byDate.get(cycle.startDate().plusDays(index));
            if (record != null) {
                maximum = Math.max(maximum, record.totalBytes());
            }
        }

        double slotWidth = chartWidth / days;
        double barWidth = Math.min(22, slotWidth * 0.62);
        int labelStep = slotWidth < 24 ? (days > 24 ? 5 : 3) : 1;
        LocalDate today = LocalDate.now();

        for (int index = 0; index < days; index++) {
            LocalDate date = cycle.startDate().plusDays(index);
            DailyRecord record = byDate.get(date);
            long offPeakBytes = record == null ? 0 : record.offPeakBytes();
            long peakBytes = record == null ? 0 : record.peakBytes();
            long totalBytes = offPeakBytes + peakBytes;

            double slotCenter = left + slotWidth * index + slotWidth / 2;
            double x = slotCenter - barWidth / 2;
            double peakHeight = chartHeight * peakBytes / maximum;
            double offPeakHeight = chartHeight * offPeakBytes / maximum;

            if (peakHeight > 0) {
                graphics.setFill(PEAK);
                graphics.fillRoundRect(x, baseline - peakHeight, barWidth, peakHeight, 5, 5);
            }
            if (offPeakHeight > 0) {
                graphics.setFill(OFF_PEAK);
                graphics.fillRoundRect(x, baseline - peakHeight - offPeakHeight, barWidth, offPeakHeight, 5, 5);
            }
            if (totalBytes == 0) {
                graphics.setFill(dark ? EMPTY_DARK : EMPTY);
                graphics.fillRoundRect(x, baseline - 3, barWidth, 3, 3, 3);
            }

            if (labelStep <= 1 || index % labelStep == 0 || index == days - 1) {
                graphics.setTextAlign(TextAlignment.CENTER);
                graphics.setTextBaseline(VPos.TOP);
                graphics.setFill(date.equals(today) ? TODAY : (dark ? LABEL_DARK : LABEL));
                graphics.setFont(Font.font(
                        "Segoe UI",
                        date.equals(today) ? FontWeight.BOLD : FontWeight.NORMAL,
                        9
                ));
                graphics.fillText(String.valueOf(date.getDayOfMonth()), slotCenter, baseline + 5);
            }
        }
    }
}
