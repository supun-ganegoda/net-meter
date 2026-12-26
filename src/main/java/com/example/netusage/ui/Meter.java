package com.example.netusage.ui;

import com.example.netusage.util.Format;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

public final class Meter extends Region {
    private static final Color TRACK = Color.web("#dce7f3");
    private static final Color PROGRESS = Color.web("#2563eb");
    private static final Color WARNING = Color.web("#e5484d");
    private static final Color VALUE = Color.web("#15243b");
    private static final Color CAPTION = Color.web("#73839a");

    private static final Color TRACK_DARK = Color.web("#2b3a52");
    private static final Color VALUE_DARK = Color.web("#e8eef7");
    private static final Color CAPTION_DARK = Color.web("#9db0c8");

    private final Canvas canvas = new Canvas();
    private long usedBytes;
    private long limitBytes;
    private boolean dark;

    public Meter() {
        getChildren().add(canvas);
        setMinSize(108, 108);
        setPrefSize(120, 120);
        setMaxSize(132, 132);
    }

    public void setUsage(long usedBytes, long limitBytes) {
        this.usedBytes = Math.max(0, usedBytes);
        this.limitBytes = Math.max(0, limitBytes);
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
        if (width <= 0 || height <= 0) {
            return;
        }

        GraphicsContext graphics = canvas.getGraphicsContext2D();
        graphics.clearRect(0, 0, width, height);

        double size = Math.min(width, height);
        double lineWidth = Math.max(8, size * 0.075);
        double radius = size / 2 - lineWidth;
        double arcSize = radius * 2;
        double x = (width - arcSize) / 2;
        double y = (height - arcSize) / 2;

        graphics.setLineCap(StrokeLineCap.ROUND);
        graphics.setLineWidth(lineWidth);
        graphics.setStroke(dark ? TRACK_DARK : TRACK);
        graphics.strokeArc(x, y, arcSize, arcSize, 225, -270, ArcType.OPEN);

        double ratio = limitBytes > 0 ? Math.min(1.0, (double) usedBytes / limitBytes) : 0;
        if (ratio > 0) {
            graphics.setStroke(ratio >= 0.9 ? WARNING : PROGRESS);
            graphics.strokeArc(x, y, arcSize, arcSize, 225, -270 * ratio, ArcType.OPEN);
        }

        long remainingBytes = Math.max(0, limitBytes - usedBytes);

        graphics.setTextAlign(TextAlignment.CENTER);
        graphics.setTextBaseline(VPos.CENTER);

        graphics.setFill(dark ? VALUE_DARK : VALUE);
        graphics.setFont(Font.font("Segoe UI", FontWeight.BOLD, size * 0.155));
        graphics.fillText(Format.decimalGigabytes(remainingBytes), width / 2, height / 2 - size * 0.035);

        graphics.setFill(dark ? CAPTION_DARK : CAPTION);
        graphics.setFont(Font.font("Segoe UI", FontWeight.NORMAL, Math.max(9, size * 0.075)));
        graphics.fillText("GB left", width / 2, height / 2 + size * 0.14);
    }
}
