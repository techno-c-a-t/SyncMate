package com.syncmate.client.theme;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.themes.FlatMacDarkLaf;

import javax.swing.UIManager;

/**
 * Installs FlatMacDarkLaf (falling back to FlatDarkLaf) and configures global UIManager defaults.
 */
public final class ThemeManager {

    private ThemeManager() {}

    /**
     * Applies the dark theme and custom UI defaults. Safe to call in headless environments.
     */
    public static void apply() {
        try {
            if (!FlatMacDarkLaf.setup()) {
                FlatDarkLaf.setup();
            }
        } catch (Throwable ignored) {
            try {
                FlatDarkLaf.setup();
            } catch (Throwable ignoredFallback) {
                // Headless or missing display environments should not crash
            }
        }

        try {
            UIManager.put("defaultFont", ThemeTypography.BODY);
            UIManager.put("Button.arc", ThemeMetrics.RADIUS_INPUT);
            UIManager.put("Component.arc", ThemeMetrics.RADIUS_INPUT);
            UIManager.put("TextComponent.arc", ThemeMetrics.RADIUS_INPUT);
            UIManager.put("ScrollBar.thumbArc", ThemeMetrics.RADIUS_PILL);
            UIManager.put("ScrollBar.width", 8);
            UIManager.put("ScrollBar.thumb", ThemePalette.BG_SURFACE_HOVER);
            UIManager.put("ScrollBar.track", ThemePalette.BG_APP);
            UIManager.put("TitlePane.unifiedBackground", true);

            UIManager.put("Panel.background", ThemePalette.BG_APP);
            UIManager.put("OptionPane.background", ThemePalette.BG_SURFACE);
            UIManager.put("OptionPane.messageForeground", ThemePalette.TEXT_PRIMARY);
            UIManager.put("Component.focusColor", ThemePalette.ACCENT);
            UIManager.put("Component.focusedBorderColor", ThemePalette.BORDER_ACCENT);
            UIManager.put("TextField.background", ThemePalette.BG_SURFACE_ALT);
            UIManager.put("TextField.foreground", ThemePalette.TEXT_PRIMARY);
            UIManager.put("TextField.caretForeground", ThemePalette.ACCENT);
            UIManager.put("PasswordField.background", ThemePalette.BG_SURFACE_ALT);
            UIManager.put("PasswordField.foreground", ThemePalette.TEXT_PRIMARY);
            UIManager.put("PasswordField.caretForeground", ThemePalette.ACCENT);
        } catch (Throwable ignored) {
            // Ignore in headless environments
        }
    }
}
