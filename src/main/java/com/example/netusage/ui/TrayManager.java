package com.example.netusage.ui;

import com.example.netusage.util.Autostart;

import javax.imageio.ImageIO;
import java.awt.AWTException;
import java.awt.EventQueue;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.io.IOException;
import java.io.InputStream;

public final class TrayManager implements AutoCloseable {
    private final SystemTray systemTray;
    private final TrayIcon trayIcon;
    private final MenuItem autostartItem;
    private volatile boolean autostartEnabled;

    public TrayManager(
            boolean autostartEnabled,
            Runnable openDashboard,
            Runnable history,
            Runnable billing,
            Runnable settings,
            Runnable quit
    ) throws IOException {
        if (!SystemTray.isSupported()) {
            throw new IOException("System tray is not supported");
        }

        this.autostartEnabled = autostartEnabled;
        this.systemTray = SystemTray.getSystemTray();
        this.trayIcon = new TrayIcon(loadImage(), "Network Usage Widget");
        this.trayIcon.setImageAutoSize(true);

        PopupMenu menu = new PopupMenu();
        menu.add(menuItem("Open Dashboard", openDashboard));
        menu.add(menuItem("History…", history));
        menu.add(menuItem("Billing cycle…", billing));
        menu.add(menuItem("Settings…", settings));
        menu.addSeparator();

        this.autostartItem = new MenuItem();
        this.autostartItem.addActionListener(event -> toggleAutostart());
        updateAutostartLabel();
        menu.add(autostartItem);
        menu.addSeparator();
        menu.add(menuItem("Quit", quit));

        trayIcon.setPopupMenu(menu);
        trayIcon.addActionListener(event -> run(openDashboard));

        try {
            EventQueue.invokeAndWait(() -> {
                try {
                    systemTray.add(trayIcon);
                } catch (AWTException exception) {
                    throw new IllegalStateException(exception);
                }
            });
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while installing tray icon", exception);
        } catch (Exception exception) {
            throw new IOException("Unable to install tray icon", exception);
        }
    }

    public void setTooltip(String text) {
        EventQueue.invokeLater(() -> trayIcon.setToolTip(text));
    }

    public void setAutostartEnabled(boolean enabled) {
        EventQueue.invokeLater(() -> {
            autostartEnabled = enabled;
            updateAutostartLabel();
        });
    }

    @Override
    public void close() {
        EventQueue.invokeLater(() -> systemTray.remove(trayIcon));
    }

    private static MenuItem menuItem(String label, Runnable action) {
        MenuItem item = new MenuItem(label);
        item.addActionListener(event -> run(action));
        item.setEnabled(action != null);
        return item;
    }

    private static void run(Runnable action) {
        if (action != null) {
            action.run();
        }
    }

    private void toggleAutostart() {
        boolean next = !autostartEnabled;
        try {
            Autostart.setEnabled(next);
            autostartEnabled = next;
            updateAutostartLabel();
            System.out.println(next ? "autostart enabled" : "autostart disabled");
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            System.err.println("Failed to update autostart: " + exception.getMessage());
        }
    }

    private void updateAutostartLabel() {
        autostartItem.setLabel(autostartEnabled ? "Autostart: On" : "Autostart: Off");
    }

    private static Image loadImage() throws IOException {
        try (InputStream stream = TrayManager.class.getResourceAsStream("/icons/tray.png")) {
            if (stream == null) {
                throw new IOException("Missing tray icon resource");
            }
            Image image = ImageIO.read(stream);
            if (image == null) {
                throw new IOException("Unable to decode tray icon resource");
            }
            return image;
        }
    }
}
