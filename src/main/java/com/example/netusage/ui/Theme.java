package com.example.netusage.ui;

import com.example.netusage.store.AppSettings.ThemeMode;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Theme {
    private static final String DARK_CLASS = "theme-dark";
    private static final Pattern LIGHT_THEME_VALUE = Pattern.compile("AppsUseLightTheme\\s+REG_DWORD\\s+0x([0-9a-fA-F]+)");

    private Theme() {
    }

    public static boolean resolveDark(ThemeMode mode, boolean systemDark) {
        Objects.requireNonNull(mode, "mode");
        return mode.isDark(systemDark);
    }

    public static boolean detectSystemDark() {
        try {
            Process process = new ProcessBuilder(
                    "reg.exe",
                    "query",
                    "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                    "/v",
                    "AppsUseLightTheme"
            ).redirectErrorStream(true).start();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return false;
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            Matcher matcher = LIGHT_THEME_VALUE.matcher(output);
            if (!matcher.find()) {
                return false;
            }
            return "0".equals(Integer.toHexString(Integer.parseInt(matcher.group(1), 16)));
        } catch (IOException | InterruptedException | NumberFormatException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    public static void applyDark(Node root, boolean dark) {
        Objects.requireNonNull(root, "root");
        root.getStyleClass().remove(DARK_CLASS);
        if (dark) {
            root.getStyleClass().add(DARK_CLASS);
        }
    }

    public static void applyDarkToPopupsDelayed(boolean dark) {
        javafx.animation.PauseTransition delay = new javafx.animation.PauseTransition(javafx.util.Duration.millis(300));
        delay.setOnFinished(event -> applyDarkToPopups(dark));
        delay.play();
    }

    public static void applyDarkToPopups(boolean dark) {
        for (Window window : Window.getWindows()) {
            if (window.getScene() == null) {
                continue;
            }
            Parent root = window.getScene().getRoot();
            if (root == null) {
                continue;
            }
            applyDarkToPopupNode(root, ".combo-box-popup", dark);
            applyDarkToPopupNode(root, ".date-picker-popup", dark);
        }
    }

    private static void applyDarkToPopupNode(Parent root, String selector, boolean dark) {
        String className = selector.substring(1);
        if (root.getStyleClass().contains(className)) {
            applyDark(root, dark);
        }
        Node node = root.lookup(selector);
        if (node != null) {
            applyDark(node, dark);
        }
    }

    public static boolean isDark(Node root) {
        return root != null && root.getStyleClass().contains(DARK_CLASS);
    }
}
