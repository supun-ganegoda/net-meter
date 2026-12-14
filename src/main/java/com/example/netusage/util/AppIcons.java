package com.example.netusage.util;

import javafx.scene.image.Image;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

public final class AppIcons {
    private static final String MAIN_ICON = "/icons/main-icon.png";

    private AppIcons() {
    }

    public static Image mainIcon() {
        try (InputStream stream = AppIcons.class.getResourceAsStream(MAIN_ICON)) {
            if (stream == null) {
                throw new IOException("Missing app icon resource: " + MAIN_ICON);
            }
            return new Image(stream);
        } catch (IOException exception) {
            throw new UncheckedIOException("Unable to load app icon", exception);
        }
    }
}
