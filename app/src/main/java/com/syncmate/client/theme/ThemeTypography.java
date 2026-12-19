package com.syncmate.client.theme;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Typography scale for the SyncMate client.
 */
public final class ThemeTypography {

    private ThemeTypography() {}

    public static final String SANS_FAMILY = resolveSansFamily();

    public static final Font DISPLAY = new Font(SANS_FAMILY, Font.BOLD, 26);
    public static final Font H1 = new Font(SANS_FAMILY, Font.BOLD, 20);
    public static final Font H2 = new Font(SANS_FAMILY, Font.BOLD, 16);
    public static final Font SUBTITLE = new Font(SANS_FAMILY, Font.PLAIN, 14);
    public static final Font BODY = new Font(SANS_FAMILY, Font.PLAIN, 13);
    public static final Font BODY_BOLD = new Font(SANS_FAMILY, Font.BOLD, 13);
    public static final Font CAPTION = new Font(SANS_FAMILY, Font.PLAIN, 11);
    public static final Font MONO_LARGE = new Font(Font.MONOSPACED, Font.BOLD, 20);
    public static final Font MONO_BODY = new Font(Font.MONOSPACED, Font.PLAIN, 12);

    private static String resolveSansFamily() {
        try {
            String[] available = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
            Set<String> set = new HashSet<>(Arrays.asList(available));
            for (String candidate : new String[]{"Inter", "Ubuntu", "DejaVu Sans"}) {
                if (set.contains(candidate)) {
                    return candidate;
                }
            }
        } catch (Throwable ignored) {
            // Headless or restricted font environment
        }
        return Font.SANS_SERIF;
    }
}
