
package com.example.netusage.ui;

import com.example.netusage.util.Autostart;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.*;
import javax.swing.plaf.basic.BasicMenuItemUI;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;
import java.io.InputStream;

public final class TrayManager implements AutoCloseable {

    // Menu colors
    private static final Color MENU_BACKGROUND = Color.WHITE;
    private static final Color MENU_BORDER = new Color(220, 225, 233);

    private static final Color TEXT_COLOR = new Color(38, 43, 52);
    private static final Color MUTED_COLOR = new Color(165, 171, 181);

    private static final Color HOVER_COLOR = new Color(234, 242, 255);

    private static final Font MENU_FONT =
            new Font("Segoe UI", Font.PLAIN, 13);

    private final SystemTray systemTray;
    private final TrayIcon trayIcon;

    private final JPopupMenu menu;
    private final JMenuItem autostartItem;
    private final JWindow popupAnchor;

    private volatile boolean autostartEnabled;
    private long lastShowRequest;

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

        this.trayIcon = new TrayIcon(
                loadImage(),
                "Network Usage Widget"
        );

        this.trayIcon.setImageAutoSize(true);

        // Transparent popup anchor.
        popupAnchor = new JWindow();
        popupAnchor.setSize(1, 1);
        popupAnchor.setBackground(new Color(0, 0, 0, 0));
        popupAnchor.setFocusableWindowState(false);

        // Custom popup.
        menu = new JPopupMenu() {
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D g2 = (Graphics2D) graphics.create();

                g2.setRenderingHint(
                        RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON
                );

                g2.setColor(MENU_BACKGROUND);

                g2.fill(
                        new RoundRectangle2D.Float(
                                0, 0,
                                getWidth(), getHeight(),
                                12, 12
                        )
                );

                g2.dispose();
            }
        };

        menu.setOpaque(false);

        menu.setBorder(
                new CompoundBorder(
                        new LineBorder(MENU_BORDER, 1, true),
                        new EmptyBorder(6, 6, 6, 6)
                )
        );

        menu.setBackground(MENU_BACKGROUND);

        // Menu items.
        menu.add(menuItem("Open Dashboard", openDashboard));
        menu.add(menuItem("History…", history));
        menu.add(menuItem("Billing cycle…", billing));
        menu.add(menuItem("Settings…", settings));

        menu.add(createSeparator());

        autostartItem = menuItem(
                autostartEnabled ? "Autostart: On" : "Autostart: Off",
                this::toggleAutostart
        );

        menu.add(autostartItem);

        menu.add(createSeparator());

        menu.add(menuItem("Quit", quit));

        // Hide anchor when popup closes.
        menu.addPopupMenuListener(
                new javax.swing.event.PopupMenuListener() {

                    @Override
                    public void popupMenuWillBecomeVisible(
                            javax.swing.event.PopupMenuEvent event) {
                    }

                    @Override
                    public void popupMenuWillBecomeInvisible(
                            javax.swing.event.PopupMenuEvent event) {
                        popupAnchor.setVisible(false);
                    }

                    @Override
                    public void popupMenuCanceled(
                            javax.swing.event.PopupMenuEvent event) {
                        popupAnchor.setVisible(false);
                    }
                }
        );

        // Left click opens dashboard.
        trayIcon.addActionListener(event -> run(openDashboard));

        // Right click opens custom menu.
        trayIcon.addMouseListener(new MouseAdapter() {

            @Override
            public void mousePressed(MouseEvent event) {
                requestMenu(event);
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                requestMenu(event);
            }
        });

        installTrayIcon();
    }

    private JMenuItem menuItem(String label, Runnable action) {

        JMenuItem item = new JMenuItem(label);

        item.setFont(MENU_FONT);
        item.setForeground(TEXT_COLOR);
        item.setBackground(MENU_BACKGROUND);

        item.setOpaque(false);
        item.setEnabled(action != null);

        item.setBorder(
                new EmptyBorder(9, 12, 9, 12)
        );

        item.setCursor(
                Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        );

        // Custom hover and disabled text rendering.
        item.setUI(new BasicMenuItemUI() {

            @Override
            protected void paintBackground(
                    Graphics graphics,
                    JMenuItem menuItem,
                    Color background
            ) {

                if (!menuItem.isEnabled()) {
                    return;
                }

                ButtonModel model = menuItem.getModel();

                if (model.isArmed() || model.isSelected()) {

                    Graphics2D g2 = (Graphics2D) graphics.create();

                    g2.setRenderingHint(
                            RenderingHints.KEY_ANTIALIASING,
                            RenderingHints.VALUE_ANTIALIAS_ON
                    );

                    g2.setColor(HOVER_COLOR);

                    g2.fillRoundRect(
                            3,
                            1,
                            menuItem.getWidth() - 6,
                            menuItem.getHeight() - 2,
                            7,
                            7
                    );

                    g2.dispose();
                }
            }

            @Override
            protected void paintText(
                    Graphics graphics,
                    JMenuItem menuItem,
                    Rectangle textRect,
                    String text
            ) {

                Color original = menuItem.getForeground();

                menuItem.setForeground(
                        menuItem.isEnabled()
                                ? TEXT_COLOR
                                : MUTED_COLOR
                );

                super.paintText(
                        graphics,
                        menuItem,
                        textRect,
                        text
                );

                menuItem.setForeground(original);
            }
        });

        item.addActionListener(event -> run(action));

        return item;
    }

    private JSeparator createSeparator() {

        JSeparator separator = new JSeparator() {

            @Override
            protected void paintComponent(Graphics graphics) {

                Graphics2D g2 = (Graphics2D) graphics.create();

                g2.setColor(new Color(230, 233, 238));

                int y = getHeight() / 2;

                g2.drawLine(
                        5, y,
                        getWidth() - 5, y
                );

                g2.dispose();
            }
        };

        separator.setPreferredSize(new Dimension(1, 11));
        separator.setOpaque(false);

        return separator;
    }

    private void requestMenu(MouseEvent event) {

        if (!event.isPopupTrigger()
                && event.getButton() != MouseEvent.BUTTON3) {
            return;
        }

        long now = System.currentTimeMillis();

        if (now - lastShowRequest < 250) {
            return;
        }

        lastShowRequest = now;

        Point pointer = MouseInfo.getPointerInfo().getLocation();

        if (menu.isVisible()) {
            menu.setVisible(false);
            return;
        }

        showMenu(pointer);
    }

    private void showMenu(Point pointer) {

        popupAnchor.setLocation(pointer.x, pointer.y);
        popupAnchor.setSize(1, 1);
        popupAnchor.setVisible(true);

        menu.show(
                popupAnchor.getContentPane(),
                0,
                0
        );
    }

    private void installTrayIcon() throws IOException {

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

            throw new IOException(
                    "Interrupted while installing tray icon",
                    exception
            );

        } catch (Exception exception) {

            throw new IOException(
                    "Unable to install tray icon",
                    exception
            );
        }
    }

    public void setTooltip(String text) {
        EventQueue.invokeLater(() -> trayIcon.setToolTip(text));
    }

    public void setAutostartEnabled(boolean enabled) {

        EventQueue.invokeLater(() -> {
            autostartEnabled = enabled;

            autostartItem.setText(
                    enabled ? "Autostart: On" : "Autostart: Off"
            );
        });
    }

    @Override
    public void close() {

        EventQueue.invokeLater(() -> {

            menu.setVisible(false);
            popupAnchor.dispose();

            systemTray.remove(trayIcon);
        });
    }

    private void toggleAutostart() {

        boolean next = !autostartEnabled;

        try {

            Autostart.setEnabled(next);

            autostartEnabled = next;

            autostartItem.setText(
                    next ? "Autostart: On" : "Autostart: Off"
            );

            System.out.println(
                    next ? "autostart enabled" : "autostart disabled"
            );

        } catch (IOException | InterruptedException exception) {

            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }

            System.err.println(
                    "Failed to update autostart: "
                            + exception.getMessage()
            );
        }
    }

    private static void run(Runnable action) {
        if (action != null) {
            action.run();
        }
    }

    private static Image loadImage() throws IOException {

        try (InputStream stream =
                     TrayManager.class.getResourceAsStream(
                             "/icons/main-icon.png"
                     )) {

            if (stream == null) {
                throw new IOException("Missing app icon resource");
            }

            Image image = ImageIO.read(stream);

            if (image == null) {
                throw new IOException("Unable to decode app icon resource");
            }

            return image;
        }
    }
}
