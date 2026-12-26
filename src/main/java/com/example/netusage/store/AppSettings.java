package com.example.netusage.store;

import com.example.netusage.core.AdapterFilter;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.List;
import java.util.Objects;

public record AppSettings(
        int sampleIntervalSeconds,
        List<String> adapterExclusions,
        boolean autostart,
        boolean alwaysOnTop,
        ThemeMode theme,
        String installPath,
        Double windowX,
        Double windowY,
        Double windowWidth,
        Double windowHeight,
        long packageSizeGb,
        int cycleStartDay
) {
    public AppSettings(
            int sampleIntervalSeconds,
            List<String> adapterExclusions,
            boolean autostart,
            boolean alwaysOnTop,
            ThemeMode theme,
            String installPath,
            Double windowX,
            Double windowY,
            Double windowWidth,
            Double windowHeight,
            long packageSizeGb,
            int cycleStartDay
    ) {
        this.sampleIntervalSeconds = sampleIntervalSeconds <= 0
                ? 5
                : Math.min(60, Math.max(1, sampleIntervalSeconds));
        this.adapterExclusions = adapterExclusions == null
                ? AdapterFilter.defaultExclusions()
                : List.copyOf(adapterExclusions);
        this.autostart = autostart;
        this.alwaysOnTop = alwaysOnTop;
        this.theme = theme == null ? ThemeMode.SYSTEM : theme;
        this.installPath = installPath;
        this.windowX = windowX;
        this.windowY = windowY;
        this.windowWidth = windowWidth;
        this.windowHeight = windowHeight;
        this.packageSizeGb = packageSizeGb <= 0 ? 85 : Math.min(10_000, packageSizeGb);
        this.cycleStartDay = cycleStartDay < 1 || cycleStartDay > 28 ? 16 : cycleStartDay;
    }

    public enum ThemeMode {
        SYSTEM,
        LIGHT,
        DARK;

        public boolean isDark(boolean systemDark) {
            return switch (this) {
                case DARK -> true;
                case LIGHT -> false;
                case SYSTEM -> systemDark;
            };
        }

        public String displayName() {
            return switch (this) {
                case SYSTEM -> "System";
                case LIGHT -> "Light";
                case DARK -> "Dark";
            };
        }
    }

    public static AppSettings defaults() {
        return new AppSettings(5, AdapterFilter.defaultExclusions(), false, false, ThemeMode.SYSTEM, null, null, null, null, null, 85, 16);
    }

    @JsonIgnore
    public AppSettings withInterval(int intervalSeconds) {
        return new AppSettings(intervalSeconds, adapterExclusions, autostart, alwaysOnTop, theme, installPath, windowX, windowY, windowWidth, windowHeight, packageSizeGb, cycleStartDay);
    }

    @JsonIgnore
    public AppSettings withExclusions(List<String> exclusions) {
        return new AppSettings(sampleIntervalSeconds, exclusions, autostart, alwaysOnTop, theme, installPath, windowX, windowY, windowWidth, windowHeight, packageSizeGb, cycleStartDay);
    }

    @JsonIgnore
    public AppSettings withAutostart(boolean enabled) {
        return new AppSettings(sampleIntervalSeconds, adapterExclusions, enabled, alwaysOnTop, theme, installPath, windowX, windowY, windowWidth, windowHeight, packageSizeGb, cycleStartDay);
    }

    @JsonIgnore
    public AppSettings withAlwaysOnTop(boolean enabled) {
        return new AppSettings(sampleIntervalSeconds, adapterExclusions, autostart, enabled, theme, installPath, windowX, windowY, windowWidth, windowHeight, packageSizeGb, cycleStartDay);
    }

    @JsonIgnore
    public AppSettings withTheme(ThemeMode newTheme) {
        return new AppSettings(sampleIntervalSeconds, adapterExclusions, autostart, alwaysOnTop, newTheme, installPath, windowX, windowY, windowWidth, windowHeight, packageSizeGb, cycleStartDay);
    }

    @JsonIgnore
    public AppSettings withInstallPath(String path) {
        return new AppSettings(sampleIntervalSeconds, adapterExclusions, autostart, alwaysOnTop, theme, path, windowX, windowY, windowWidth, windowHeight, packageSizeGb, cycleStartDay);
    }

    @JsonIgnore
    public AppSettings withWindow(Double x, Double y, Double width, Double height) {
        return new AppSettings(sampleIntervalSeconds, adapterExclusions, autostart, alwaysOnTop, theme, installPath, x, y, width, height, packageSizeGb, cycleStartDay);
    }

    @JsonIgnore
    public AppSettings withPackageSizeGb(long gb) {
        return new AppSettings(sampleIntervalSeconds, adapterExclusions, autostart, alwaysOnTop, theme, installPath, windowX, windowY, windowWidth, windowHeight, gb, cycleStartDay);
    }

    @JsonIgnore
    public AppSettings withCycleStartDay(int day) {
        return new AppSettings(sampleIntervalSeconds, adapterExclusions, autostart, alwaysOnTop, theme, installPath, windowX, windowY, windowWidth, windowHeight, packageSizeGb, day);
    }

    @JsonIgnore
    public long packageSizeBytes() {
        return Math.multiplyExact(packageSizeGb, 1_000_000_000L);
    }

    public static AppSettings copyOf(AppSettings other) {
        Objects.requireNonNull(other, "other");
        return new AppSettings(
                other.sampleIntervalSeconds,
                other.adapterExclusions,
                other.autostart,
                other.alwaysOnTop,
                other.theme,
                other.installPath,
                other.windowX,
                other.windowY,
                other.windowWidth,
                other.windowHeight,
                other.packageSizeGb,
                other.cycleStartDay
        );
    }
}
