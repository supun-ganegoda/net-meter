
package com.example.netusage.ui;

import com.example.netusage.util.Autostart;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.*;
import com.sun.jna.platform.win32.WinUser;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.*;
import javax.swing.plaf.basic.BasicMenuItemUI;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class TrayManager implements AutoCloseable {

    private static final int WM_LBUTTONDOWN = 0x0201;
    private static final int WM_RBUTTONDOWN = 0x0204;
    private static final int WM_MBUTTONDOWN = 0x0207;
    private static final int WM_XBUTTONDOWN = 0x020B;

    private static final Color MENU_BACKGROUND = Color.WHITE;
    private static final Color MENU_BORDER = new Color(220, 225, 233);
    private static final Color TEXT_COLOR = new Color(38, 43, 52);
    private static final Color MUTED_COLOR = new Color(165, 171, 181);
    private static final Color HOVER_COLOR = new Color(234, 242, 255);

    private static final Font MENU_FONT =
            new Font("Segoe UI", Font.PLAIN, 12);

    private static final int ITEM_PADDING_VERTICAL = 3;
    private static final int ITEM_PADDING_HORIZONTAL = 7;

    private final SystemTray systemTray;
    private final TrayIcon trayIcon;

    private final JWindow popupWindow;
    private final JPanel menuPanel;
    private final JMenuItem autostartItem;

    private volatile boolean autostartEnabled;
    private volatile boolean closing;
    private volatile Consumer<Boolean> autostartChangedListener;

    // Native Windows mouse hook
    private volatile WinUser.HHOOK mouseHook;
    private volatile Rectangle popupBounds;

    private volatile int hookThreadId;

    private Thread hookThread;
    private WinUser.LowLevelMouseProc mouseHookCallback;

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

        trayIcon.setImageAutoSize(true);

        // Popup window
        popupWindow = new JWindow();

        popupWindow.setType(Window.Type.POPUP);
        popupWindow.setFocusableWindowState(true);
        popupWindow.setAutoRequestFocus(true);
        popupWindow.setAlwaysOnTop(true);
        popupWindow.setBackground(new Color(0, 0, 0, 0));

        popupWindow.addWindowFocusListener(new WindowAdapter() {

            @Override
            public void windowLostFocus(WindowEvent event) {
                hideMenu();
            }
        });

        // Menu panel
        menuPanel = new JPanel();

        menuPanel.setLayout(
                new BoxLayout(menuPanel, BoxLayout.Y_AXIS)
        );

        menuPanel.setBackground(MENU_BACKGROUND);
        menuPanel.setOpaque(false);

        menuPanel.setBorder(
                new CompoundBorder(
                        new LineBorder(MENU_BORDER, 1, true),
                        new EmptyBorder(4, 5, 4, 5)
                )
        );

        menuPanel.add(menuItem("Open Dashboard", openDashboard));
        menuPanel.add(menuItem("History…", history));
        menuPanel.add(menuItem("Billing cycle…", billing));
        menuPanel.add(menuItem("Settings…", settings));

        menuPanel.add(createSeparator());

        autostartItem = menuItem(
                autostartEnabled ? "Autostart: On" : "Autostart: Off",
                this::toggleAutostart
        );

        menuPanel.add(autostartItem);

        menuPanel.add(createSeparator());

        menuPanel.add(menuItem("Quit", quit));

        // Rounded background
        JPanel backgroundPanel = new JPanel(new BorderLayout()) {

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

                super.paintComponent(graphics);
            }
        };

        backgroundPanel.setOpaque(false);
        backgroundPanel.add(menuPanel, BorderLayout.CENTER);

        popupWindow.setContentPane(backgroundPanel);

        // Tray mouse events
        trayIcon.addMouseListener(new MouseAdapter() {

            @Override
            public void mouseReleased(MouseEvent event) {

                if (event.getButton() == MouseEvent.BUTTON1) {

                    hideMenu();
                    run(openDashboard);

                } else if (event.getButton() == MouseEvent.BUTTON3
                        || event.isPopupTrigger()) {

                    requestMenu();
                }
            }
        });

        installTrayIcon();

        // Start native mouse hook
        startMouseHook();
    }

    // -------------------------------------------------
    // Native Windows mouse hook
    // -------------------------------------------------

    private void startMouseHook() throws IOException {

        if (!System.getProperty("os.name")
                .toLowerCase()
                .contains("windows")) {

            return;
        }

        CountDownLatch initialized = new CountDownLatch(1);

        hookThread = new Thread(() -> {

            hookThreadId = Kernel32.INSTANCE.GetCurrentThreadId();

            mouseHookCallback = (nCode, wParam, info) -> {

                if (nCode >= 0 && !closing) {

                    int message = wParam.intValue();

                    if (message == WM_LBUTTONDOWN
                            || message == WM_RBUTTONDOWN
                            || message == WM_MBUTTONDOWN
                            || message == WM_XBUTTONDOWN) {

                        Rectangle bounds = popupBounds;

                        if (bounds != null
                                && !bounds.contains(
                                info.pt.x,
                                info.pt.y
                        )) {

                            EventQueue.invokeLater(() -> {

                                if (popupWindow.isVisible()) {
                                    hideMenu();
                                }
                            });
                        }
                    }
                }

                return User32.INSTANCE.CallNextHookEx(
                        mouseHook,
                        nCode,
                        wParam,
                        new LPARAM(
                                com.sun.jna.Pointer.nativeValue(info.getPointer())
                        ));
            };

            mouseHook = User32.INSTANCE.SetWindowsHookEx(
                    WinUser.WH_MOUSE_LL,
                    mouseHookCallback,
                    null,
                    0
            );

            initialized.countDown();

            if (mouseHook == null) {
                System.err.println(
                        "Unable to install Windows mouse hook: "
                                + Native.getLastError()
                );
                return;
            }

            WinUser.MSG message = new WinUser.MSG();

            while (!closing) {

                int result = User32.INSTANCE.GetMessage(
                        message,
                        null,
                        0,
                        0
                );

                if (result <= 0) {
                    break;
                }

                User32.INSTANCE.TranslateMessage(message);
                User32.INSTANCE.DispatchMessage(message);
            }

            if (mouseHook != null) {

                User32.INSTANCE.UnhookWindowsHookEx(mouseHook);
                mouseHook = null;
            }

        }, "Tray-Native-Mouse-Hook");

        hookThread.setDaemon(true);
        hookThread.start();

        try {

            if (!initialized.await(5, TimeUnit.SECONDS)) {
                throw new IOException(
                        "Timed out initializing Windows mouse hook"
                );
            }

            if (mouseHook == null) {
                throw new IOException(
                        "Unable to initialize Windows mouse hook"
                );
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IOException(
                    "Interrupted while initializing mouse hook",
                    exception
            );
        }
    }

    private void stopMouseHook() {

        if (hookThreadId != 0) {

            User32.INSTANCE.PostThreadMessage(
                    hookThreadId,
                    WinUser.WM_QUIT,
                    new WPARAM(0),
                    new LPARAM(0)
            );
        }

        if (mouseHook != null) {

            User32.INSTANCE.UnhookWindowsHookEx(mouseHook);
            mouseHook = null;
        }

        if (hookThread != null) {
            hookThread.interrupt();
        }

        popupBounds = null;
    }

    // -------------------------------------------------
    // Menu items
    // -------------------------------------------------

    private JMenuItem menuItem(String label, Runnable action) {

        JMenuItem item = new JMenuItem(label);

        item.setFont(MENU_FONT);
        item.setForeground(TEXT_COLOR);
        item.setBackground(MENU_BACKGROUND);
        item.setOpaque(false);
        item.setEnabled(action != null);
        item.setAlignmentX(Component.LEFT_ALIGNMENT);

        item.setBorder(
                new EmptyBorder(
                        ITEM_PADDING_VERTICAL,
                        ITEM_PADDING_HORIZONTAL,
                        ITEM_PADDING_VERTICAL,
                        ITEM_PADDING_HORIZONTAL
                )
        );

        item.setCursor(
                Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        );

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
                            3, 1,
                            menuItem.getWidth() - 6,
                            menuItem.getHeight() - 2,
                            7, 7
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

        item.addActionListener(event -> {

            hideMenu();
            run(action);

        });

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

        separator.setPreferredSize(new Dimension(1, 7));
        separator.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 7)
        );

        separator.setOpaque(false);

        return separator;
    }

    // -------------------------------------------------
    // Show / hide popup
    // -------------------------------------------------

    private void requestMenu() {

        long now = System.currentTimeMillis();

        if (now - lastShowRequest < 250) {
            return;
        }

        lastShowRequest = now;

        if (popupWindow.isVisible()) {
            hideMenu();
        } else {
            showMenu();
        }
    }

    private void showMenu() {

        if (closing) {
            return;
        }

        popupWindow.pack();

        Dimension size = popupWindow.getSize();

        Point pointer = MouseInfo.getPointerInfo().getLocation();

        GraphicsConfiguration gc =
                popupWindow.getGraphicsConfiguration();

        Rectangle screen = gc.getBounds();

        Insets insets =
                Toolkit.getDefaultToolkit().getScreenInsets(gc);

        Rectangle usable = new Rectangle(
                screen.x + insets.left,
                screen.y + insets.top,
                screen.width - insets.left - insets.right,
                screen.height - insets.top - insets.bottom
        );

        int x = pointer.x;
        int y = pointer.y;

        if (x + size.width > usable.x + usable.width) {
            x = usable.x + usable.width - size.width;
        }

        if (y + size.height > usable.y + usable.height) {
            y = pointer.y - size.height;
        }

        x = Math.max(usable.x, x);
        y = Math.max(usable.y, y);

        popupWindow.setLocation(x, y);

        // Store actual screen bounds for native hook.
        popupBounds = new Rectangle(
                x,
                y,
                size.width,
                size.height
        );

        popupWindow.setVisible(true);
        popupWindow.toFront();
        popupWindow.requestFocus();
    }

    private void hideMenu() {

        if (!EventQueue.isDispatchThread()) {
            EventQueue.invokeLater(this::hideMenu);
            return;
        }

        popupBounds = null;

        if (popupWindow.isVisible()) {
            popupWindow.setVisible(false);
        }
    }

    // -------------------------------------------------
    // Tray installation
    // -------------------------------------------------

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

    // -------------------------------------------------
    // Public methods
    // -------------------------------------------------

    public void setTooltip(String text) {

        EventQueue.invokeLater(() ->
                trayIcon.setToolTip(text)
        );
    }

    public void setAutostartChangedListener(Consumer<Boolean> listener) {
        autostartChangedListener = listener;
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

            closing = true;

            hideMenu();
            stopMouseHook();

            popupWindow.dispose();

            systemTray.remove(trayIcon);
        });
    }

    // -------------------------------------------------
    // Autostart
    // -------------------------------------------------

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

            Consumer<Boolean> listener = autostartChangedListener;
            if (listener != null) {
                listener.accept(next);
            }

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

    // -------------------------------------------------
    // Helpers
    // -------------------------------------------------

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
