package com.net.meter.util;

public enum TimeBucket {
    OFF_PEAK("off-peak"),
    PEAK("peak");

    private final String label;

    TimeBucket(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
