package com.parking.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Font;
import java.awt.Window;

/**
 * Manages the Smart City Emerald Green FlatLaf theme with Light and Dark mode switching.
 */
public final class ThemeManager {

    public static final Color EMERALD = new Color(16, 185, 129);
    public static final Color EMERALD_DARK = new Color(6, 95, 70);
    public static final Color EMERALD_DEEP = new Color(6, 78, 59);
    public static final Color AVAILABLE_GREEN = new Color(16, 185, 129);
    public static final Color OCCUPIED_RED = new Color(239, 68, 68);
    public static final Color RESERVED_ORANGE = new Color(245, 158, 11);
    public static final Color DISABLED_GREY = new Color(148, 163, 184);

    public static final Color LIGHT_BG = new Color(244, 247, 250);
    public static final Color LIGHT_CARD = Color.WHITE;
    public static final Color LIGHT_TEXT = new Color(30, 41, 59);
    public static final Color LIGHT_MUTED = new Color(100, 116, 139);
    public static final Color LIGHT_BORDER = new Color(226, 232, 240);

    public static final Color DARK_BG = new Color(15, 23, 42);
    public static final Color DARK_CARD = new Color(30, 41, 59);
    public static final Color DARK_TEXT = new Color(241, 245, 249);
    public static final Color DARK_MUTED = new Color(148, 163, 184);
    public static final Color DARK_BORDER = new Color(51, 65, 85);

    private static volatile boolean darkMode = false;

    private ThemeManager() {
    }

    public static boolean isDarkMode() {
        return darkMode;
    }

    public static void applyTheme(boolean dark) {
        darkMode = dark;
        try {
            UIManager.put("Button.arc", 10);
            UIManager.put("Component.arc", 10);
            UIManager.put("TextComponent.arc", 8);
            UIManager.put("ProgressBar.arc", 10);
            UIManager.put("ScrollBar.width", 10);
            UIManager.put("Component.focusWidth", 1);
            UIManager.put("Component.focusColor", EMERALD);
            UIManager.put("Button.default.background", EMERALD);
            UIManager.put("Button.default.foreground", Color.WHITE);
            UIManager.put("TabbedPane.selectedBackground", EMERALD);
            UIManager.put("Table.selectionBackground", new Color(16, 185, 129, 45));
            UIManager.put("Table.selectionForeground", dark ? DARK_TEXT : LIGHT_TEXT);
            UIManager.put("defaultFont", new Font("Segoe UI", Font.PLAIN, 13));

            if (dark) {
                FlatDarkLaf.setup();
            } else {
                FlatLightLaf.setup();
            }
            FlatLaf.updateUI();
            for (Window window : Window.getWindows()) {
                SwingUtilities.updateComponentTreeUI(window);
            }
        } catch (Exception ignored) {
        }
    }

    public static Color bg() {
        return darkMode ? DARK_BG : LIGHT_BG;
    }

    public static Color card() {
        return darkMode ? DARK_CARD : LIGHT_CARD;
    }

    public static Color text() {
        return darkMode ? DARK_TEXT : LIGHT_TEXT;
    }

    public static Color muted() {
        return darkMode ? DARK_MUTED : LIGHT_MUTED;
    }

    public static Color border() {
        return darkMode ? DARK_BORDER : LIGHT_BORDER;
    }
}
