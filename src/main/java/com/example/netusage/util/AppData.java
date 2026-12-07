package com.example.netusage.util;

import java.nio.file.Path;

public final class AppData {
    private static final String DIRECTORY_NAME = "NetworkUsageWidget";

    private AppData() {
    }

    public static Path directory() {
        String appData = System.getenv("APPDATA");
        Path root = appData == null || appData.isBlank()
                ? Path.of(System.getProperty("user.home"))
                : Path.of(appData);
        return root.resolve(DIRECTORY_NAME);
    }
}
